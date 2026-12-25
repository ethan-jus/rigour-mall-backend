package com.rigour.mall.usecase.aftersale;

import com.rigour.mall.aftersale.api.AfterSaleCases;
import com.rigour.mall.aftersale.api.AfterSaleCases.Head;
import com.rigour.mall.aftersale.api.AfterSaleCases.Item;
import com.rigour.mall.identity.api.CheckoutBuyerReads;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.supply.api.WarehouseDirectory;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.usecase.aftersale.AfterSaleData.Batch;
import com.rigour.mall.usecase.aftersale.AfterSaleData.Origin;
import com.rigour.mall.usecase.aftersale.AfterSaleView.Activity;
import com.rigour.mall.usecase.aftersale.AfterSaleView.Goods;
import com.rigour.mall.usecase.aftersale.AfterSaleView.Stock;
import com.rigour.mall.usecase.finance.returns.AfterSaleSettlement;
import com.rigour.mall.usecase.finance.returns.AfterSaleSettlement.Result;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AfterSaleQueries {
    private final AfterSaleCases cases;
    private final AfterSaleData data;
    private final TradeOrderReads orders;
    private final CheckoutBuyerReads buyers;
    private final WarehouseDirectory warehouses;
    private final AfterSaleFiles files;
    private final AfterSaleFulfillment fulfillment;

    AfterSaleQueries(
            AfterSaleCases cases,
            AfterSaleData data,
            TradeOrderReads orders,
            CheckoutBuyerReads buyers,
            WarehouseDirectory warehouses,
            AfterSaleFiles files,
            AfterSaleFulfillment fulfillment) {
        this.cases = cases;
        this.data = data;
        this.orders = orders;
        this.buyers = buyers;
        this.warehouses = warehouses;
        this.files = files;
        this.fulfillment = fulfillment;
    }

    record Context(AfterSaleAccess access, OrderHead order, Batch batch, Head head, List<Item> items,
                   Decisions decisions, boolean whole) {
        List<String> actions() {
            return decisions.allowed(items);
        }

        Item item(long id) {
            return items.stream().filter(i -> i.id() == id).findFirst().orElseThrow(AfterSaleAccess::missing);
        }

        List<String> actions(Item item) {
            return decisions.byItem().getOrDefault(item.id(), List.of());
        }
    }

    void requireScope(AfterSaleAccess access, String warehouseAction) {
        if (access.warehouseId() == null) {
            AfterSaleAccess.require(access.canReadOrder());
            if (!warehouseAction.isEmpty()) {
                AfterSaleAccess.require(!access.warehouseUnits(warehouseAction).isEmpty());
            }
        } else {
            var units = access.warehouseUnits(warehouseAction);
            AfterSaleAccess.require(!units.isEmpty());
            warehouses.get(units, access.warehouseId());
        }
    }

    OrderHead order(AfterSaleAccess access, String orderNo) {
        requireScope(access, "");
        return visibleOrder(access, orderNo);
    }

    private OrderHead visibleOrder(AfterSaleAccess access, String orderNo) {
        var order = orders.find(orderNo);
        if (order == null || !orderNo.equals(order.orderNo())) {
            throw AfterSaleAccess.missing();
        }
        if (access.mini()) {
            var buyer = buyers.findActiveBuyer(access.id());
            if (buyer == null || !order.userNo().equals(buyer.userNo())) {
                throw AfterSaleAccess.missing();
            }
        }
        return order;
    }

    @Transactional(readOnly = true)
    public AfterSaleView.Options options(AfterSaleAccess access, String orderNo) {
        AfterSaleAccess.require(access.mini() || access.sales("Apply"));
        var order = order(access, orderNo);
        var candidates = data.load(List.of(orderNo)).origins().values().stream()
                .filter(o -> access.visible(o.delivery()) && o.delivery().active())
                .map(AfterSaleQueries::goods)
                .sorted(java.util.Comparator.comparingLong(Goods::receiptId)).toList();
        if (access.warehouseId() != null && candidates.isEmpty()) {
            throw AfterSaleAccess.missing();
        }
        return new AfterSaleView.Options(orderNo, customer(order),
                order.closedAt() == null ? candidates : List.of());
    }

    private static String customer(OrderHead order) {
        return order.clubCode() == null ? order.userNo() : order.clubCode();
    }

    private static Goods goods(Origin origin) {
        if (origin == null) {
            return null;
        }
        var r = origin.receipt();
        var d = origin.delivery();
        return new Goods(r.receiptId(), r.sourceId(), r.acceptanceNo(), r.acceptedAt(), r.shipmentNo(), d.shipmentItemId(),
                d.warehouseName(), r.itemKind(), r.skuCode(), r.productName(), r.spec(), r.signedQty(), origin.available());
    }

    private static List<String> lineActions(AfterSaleAccess access, Item item, Batch batch,
                                            Set<Long> sent, Set<Long> reserved) {
        var origin = batch.origin(item);
        if (origin == null || !origin.delivery().active()
                || !Set.of("RETURNING", "INSPECTING").contains(item.status())) {
            return List.of();
        }
        if ("WAITING".equals(item.progress()) && item.received() == 0 && item.approved() > 0
                && access.warehouse("Check", origin.delivery())) {
            return List.of("WAREHOUSE_CHECK");
        }
        if (!"EXCHANGE".equals(item.type()) || item.received() != item.approved()) {
            return List.of();
        }
        if (sent.contains(item.id())) {
            return List.of("EXCHANGE_RECEIPT");
        }
        if (access.warehouse("Ship", origin.delivery())) {
            if ("WAIT_STOCK".equals(item.progress())) {
                return List.of("RESERVE");
            }
            if ("RESEND".equals(item.progress()) && reserved.contains(item.id())) {
                return List.of("EXCHANGE_SHIP");
            }
        }
        return List.of();
    }

    /** 整单操作以所有明细为准；仓库列表每行只合并本行可办操作。 */
    private record Decisions(List<String> head, Map<Long, List<String>> byItem, Result settlement) {
        List<String> allowed(List<Item> items) {
            var result = new ArrayList<>(head);
            items.stream().flatMap(i -> byItem.getOrDefault(i.id(), List.of()).stream())
                    .distinct().forEach(result::add);
            return result;
        }
    }

    private Decisions decisions(AfterSaleAccess access, List<Item> items, Batch batch, boolean whole,
                                Map<String, Map<String, Result>> cache, Set<Long> reserved) {
        var actions = new ArrayList<String>();
        actions.add("DETAIL");
        var byItem = new HashMap<Long, List<String>>();
        Set<Long> sent = whole && cache != null && access.sales("Close") ? fulfillment.sent(items, batch) : Set.of();
        for (var item : items) {
            byItem.put(item.id(), lineActions(access, item, batch, sent, reserved));
        }
        if (!whole || items.isEmpty() || items.stream().anyMatch(i -> batch.origin(i) == null)) {
            return new Decisions(actions, byItem, null);
        }
        var first = items.getFirst();
        if ("PENDING_REVIEW".equals(first.status()) && access.sales("Review")) {
            actions.add("REVIEW");
        }
        if ("APPROVED".equals(first.status()) && (access.mini() || access.sales("Return"))) {
            actions.add("RETURN_SHIP");
        }
        // 仓库全量列表不加载整单清算与签收凭据，这些动作在详情中按权限实时判定。
        if (cache == null) {
            return new Decisions(actions, byItem, null);
        }
        Result settlement = null;
        if ("RETURN_REFUND".equals(first.type()) && !access.mini() && access.canReadOrder()
                && Set.of("INSPECTING", "COMPLETED").contains(first.status())) {
            settlement = cache.computeIfAbsent(first.orderNo(), fulfillment::statuses)
                    .getOrDefault(first.no(), AfterSaleSettlement.notPosted());
        }
        if (access.sales("Close") && "INSPECTING".equals(first.status()) && fulfillment.fulfilled(items, batch)) {
            if (settlement != null && "NOT_POSTED".equals(settlement.status())) {
                actions.add("SETTLE");
            } else if ("EXCHANGE".equals(first.type())
                    || settlement != null && Set.of("REFUNDED", "ADJUSTED").contains(settlement.status())) {
                actions.add("CLOSE");
            }
        }
        return new Decisions(actions, byItem, settlement);
    }

    private Context context(AfterSaleAccess access, OrderHead order, Batch batch, Head head,
                            Map<String, Map<String, Result>> cache) {
        var all = batch.items().stream().filter(i -> head.no().equals(i.no())).toList();
        var items = all.stream().filter(i -> {
            var origin = batch.origin(i);
            return access.visible(origin == null ? null : origin.delivery());
        }).toList();
        if (access.warehouseId() != null && items.isEmpty()) {
            throw AfterSaleAccess.missing();
        }
        boolean whole = all.size() == items.size();
        if (orderReader(access)) {
            return new Context(access, order, batch, head, items, new Decisions(List.of("DETAIL"), Map.of(), null), whole);
        }
        var reserved = fulfillment.readyToShip(access, items, batch);
        return new Context(access, order, batch, head, items,
                decisions(access, items, batch, whole, cache, reserved), whole);
    }

    Context context(AfterSaleAccess access, String orderNo, String no) {
        return scopedContext(access, order(access, orderNo), no);
    }

    private Context scopedContext(AfterSaleAccess access, OrderHead order, String no) {
        String orderNo = order.orderNo();
        var head = cases.heads(orderNo).stream().filter(h -> no.equals(h.no()) && orderNo.equals(h.orderNo())
                && h.userNo().equals(order.userNo())).findFirst().orElseThrow(AfterSaleAccess::missing);
        return context(access, order, data.load(List.of(orderNo)), head, new HashMap<>());
    }

    @Transactional(readOnly = true)
    public AfterSaleView detail(AfterSaleAccess access, String orderNo, String no) {
        // 只有详情 GET 能走订单只读路径。上传、写操作和指定仓库的查询仍按原范围检查。
        var context = orderReader(access) ? scopedContext(access, visibleOrder(access, orderNo), no)
                : context(access, orderNo, no);
        var head = context.head();
        var received = access.mini() ? Set.<Long>of() : fulfillment.receivedItems(context.items(), context.batch());
        var lines = context.items().stream().map(i -> {
            var origin = context.batch().origin(i);
            return new AfterSaleView.Line(i.id(), goods(origin), i.skuCode(), i.applied(), i.approved(),
                    i.received(), origin == null ? "UNKNOWN" : i.progress(), context.actions(i),
                    origin == null || access.mini() ? null : received.contains(i.id()));
        }).toList();
        return new AfterSaleView(no, orderNo, head.type(), head.source(), head.status(), head.reason(),
                context.whole() ? head.description() : null,
                context.actions().contains("REVIEW") ? customer(context.order()) : null,
                head.version(), head.createdAt(),
                context.actions(), lines, files.history(context), context.decisions().settlement());
    }

    private static boolean orderReader(AfterSaleAccess access) {
        return access.warehouseId() == null && access.global("orders") && !access.canReadOrder();
    }

    /** 单纯查看订单时只核实售后归属，无需加载仓库动作。 */
    public Map<String, List<String>> summary(AfterSaleAccess access, OrderHead order) {
        if (orderReader(access)) {
            return cases.heads(order.orderNo()).stream()
                    .filter(h -> order.userNo().equals(h.userNo()) && order.orderNo().equals(h.orderNo()))
                    .collect(Collectors.toMap(Head::no, h -> List.of("DETAIL")));
        }
        if (!access.canReadOrder()) {
            return Map.of();
        }
        var batch = data.load(List.of(order.orderNo()));
        var result = new HashMap<String, List<String>>();
        var cache = new HashMap<String, Map<String, Result>>();
        for (var head : cases.heads(order.orderNo())) {
            if (head.userNo().equals(order.userNo()) && head.orderNo().equals(order.orderNo())) {
                result.put(head.no(), context(access, order, batch, head, cache).actions());
            }
        }
        return result;
    }

    @Transactional(readOnly = true)
    public List<Summary> list(AfterSaleAccess access, String orderNo) {
        AfterSaleAccess.require(access.warehouseId() == null);
        var order = order(access, orderNo);
        var actions = summary(access, order);
        return cases.heads(orderNo).stream().filter(h -> actions.containsKey(h.no()))
                .map(h -> new Summary(h.no(), h.type(), h.status(), h.createdAt(), actions.get(h.no()))).toList();
    }

    @Schema(name = "AfterSaleSummary")
    public record Summary(String afterSaleNo, String type, String status, java.time.Instant createdAt,
                          List<String> allowedActions) {}

    public record WarehouseRows(List<Activity> rows, Map<Long, Integer> available, Map<Long, Integer> signed) {}

    /** 仅接收本仓库存快照中的配送单与订单对。旧单保留只读基础信息。 */
    public WarehouseRows warehouse(Actor actor, long warehouse, Map<String, String> shipments) {
        var access = AfterSaleAccess.admin(actor, warehouse);
        var batch = data.load(shipments.values().stream().distinct().toList());
        var byNo = batch.items().stream().collect(Collectors.groupingBy(Item::no));
        var available = new HashMap<Long, Integer>();
        var signed = new HashMap<Long, Integer>();
        for (var origin : batch.origins().values()) {
            var delivery = origin.delivery();
            if (access.visible(delivery) && delivery.orderNo().equals(shipments.get(delivery.shipmentNo()))) {
                signed.put(delivery.shipmentItemId(), origin.receipt().signedQty());
                if (access.sales("Apply") && delivery.active() && origin.available() > 0) {
                    available.put(delivery.shipmentItemId(), origin.available());
                }
            }
        }
        var reserved = fulfillment.readyToShip(access, batch.items(), batch);
        var decisions = new HashMap<String, Decisions>();
        var rows = new ArrayList<Activity>();
        for (var item : batch.items()) {
            if (!AfterSaleData.occupies(item) || item.shipmentNo() == null
                    || !item.orderNo().equals(shipments.get(item.shipmentNo()))) {
                continue;
            }
            var origin = batch.origin(item);
            Stock detail = null;
            boolean done = "DONE".equals(item.progress()) || "SENT".equals(item.progress())
                    || "COMPLETED".equals(item.status());
            if (origin != null && access.visible(origin.delivery())) {
                var allowed = decisions.computeIfAbsent(item.no(), no -> {
                    var all = byNo.get(no);
                    var visible = all.stream().filter(i -> batch.origin(i) != null
                            && access.visible(batch.origin(i).delivery())).toList();
                    return decisions(access, visible, batch, visible.size() == all.size(), null, reserved);
                }).allowed(List.of(item));
                detail = new Stock(item.type(), item.source(), item.status(), item.progress(), item.reason(),
                        origin.receipt().productName(), origin.receipt().spec(), item.applied(), item.received(), allowed);
            }
            rows.add(new Activity(item.no(), item.id(), item.orderNo(), item.skuCode(), item.kind(), item.createdAt(),
                    item.trackingNo(), done, done ? item.received() : item.applied(), detail));
        }
        return new WarehouseRows(rows, available, signed);
    }
}
