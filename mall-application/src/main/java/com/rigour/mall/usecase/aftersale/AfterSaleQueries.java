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

    AfterSaleQueries(
            AfterSaleCases cases,
            AfterSaleData data,
            TradeOrderReads orders,
            CheckoutBuyerReads buyers,
            WarehouseDirectory warehouses,
            AfterSaleFiles files) {
        this.cases = cases;
        this.data = data;
        this.orders = orders;
        this.buyers = buyers;
        this.warehouses = warehouses;
        this.files = files;
    }

    record Context(AfterSaleAccess access, OrderHead order, Batch batch, Head head, List<Item> items,
                   List<String> actions, boolean whole) {
        Item item(long id) {
            return items.stream().filter(i -> i.id() == id).findFirst().orElseThrow(AfterSaleAccess::missing);
        }

        List<String> actions(Item item) {
            return lineActions(access, item, batch.origin(item));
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

    private static List<String> lineActions(AfterSaleAccess access, Item item, Origin origin) {
        if (origin == null || !origin.delivery().active()
                || !Set.of("RETURNING", "INSPECTING").contains(item.status())) {
            return List.of();
        }
        if ("WAITING".equals(item.progress()) && item.received() < item.approved()
                && access.warehouse("Check", origin.delivery())) {
            return List.of("WAREHOUSE_CHECK");
        }
        if ("RESEND".equals(item.progress()) && "EXCHANGE".equals(item.type())
                && item.received() == item.approved() && access.warehouse("Ship", origin.delivery())) {
            return List.of("EXCHANGE_SHIP");
        }
        return List.of();
    }

    private static List<String> actions(AfterSaleAccess access, String status, List<Item> items,
                                        Batch batch, boolean whole) {
        var result = new ArrayList<String>();
        result.add("DETAIL");
        if (whole && !items.isEmpty() && items.stream().allMatch(i -> batch.origin(i) != null)) {
            if ("PENDING_REVIEW".equals(status) && access.sales("Review")) {
                result.add("REVIEW");
            }
            if ("APPROVED".equals(status) && (access.mini() || access.sales("Return"))) {
                result.add("RETURN_SHIP");
            }
        }
        items.stream().flatMap(i -> lineActions(access, i, batch.origin(i)).stream()).distinct().forEach(result::add);
        return result;
    }

    private Context context(AfterSaleAccess access, OrderHead order, Batch batch, Head head) {
        var all = batch.items().stream().filter(i -> head.no().equals(i.no())).toList();
        var items = all.stream().filter(i -> {
            var origin = batch.origin(i);
            return access.visible(origin == null ? null : origin.delivery());
        }).toList();
        if (access.warehouseId() != null && items.isEmpty()) {
            throw AfterSaleAccess.missing();
        }
        boolean whole = all.size() == items.size();
        return new Context(access, order, batch, head, items, actions(access, head.status(), items, batch, whole), whole);
    }

    Context context(AfterSaleAccess access, String orderNo, String no) {
        var order = order(access, orderNo);
        var head = cases.heads(orderNo).stream().filter(h -> no.equals(h.no()) && orderNo.equals(h.orderNo())
                && h.userNo().equals(order.userNo())).findFirst().orElseThrow(AfterSaleAccess::missing);
        return context(access, order, data.load(List.of(orderNo)), head);
    }

    @Transactional(readOnly = true)
    public AfterSaleView detail(AfterSaleAccess access, String orderNo, String no) {
        var context = context(access, orderNo, no);
        var head = context.head();
        var lines = context.items().stream().map(i -> {
            var origin = context.batch().origin(i);
            return new AfterSaleView.Line(i.id(), goods(origin), i.skuCode(), i.applied(), i.approved(),
                    i.received(), origin == null ? "UNKNOWN" : i.progress(), context.actions(i));
        }).toList();
        return new AfterSaleView(no, orderNo, head.type(), head.source(), head.status(), head.reason(),
                context.whole() ? head.description() : null,
                context.actions().contains("REVIEW") ? customer(context.order()) : null,
                head.version(), head.createdAt(),
                context.actions(), lines, files.history(context));
    }

    /** 订单读取和买家列表复用动作判定，无新增权限时旧摘要保持空操作。 */
    public Map<String, List<String>> summary(AfterSaleAccess access, OrderHead order) {
        if (!access.canReadOrder()) {
            return Map.of();
        }
        var batch = data.load(List.of(order.orderNo()));
        var result = new HashMap<String, List<String>>();
        for (var head : cases.heads(order.orderNo())) {
            if (head.userNo().equals(order.userNo()) && head.orderNo().equals(order.orderNo())) {
                result.put(head.no(), context(access, order, batch, head).actions());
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

    public record WarehouseRows(List<Activity> rows, Map<Long, Integer> available) {}

    /** 仅接收本仓库存快照中的配送单与订单对。旧单保留只读基础信息。 */
    public WarehouseRows warehouse(Actor actor, long warehouse, Map<String, String> shipments) {
        var access = AfterSaleAccess.admin(actor, warehouse);
        var batch = data.load(shipments.values().stream().distinct().toList());
        var byNo = batch.items().stream().collect(Collectors.groupingBy(Item::no));
        var available = new HashMap<Long, Integer>();
        if (access.sales("Apply")) {
            for (var origin : batch.origins().values()) {
                var delivery = origin.delivery();
                if (delivery.active() && access.visible(delivery) && origin.available() > 0) {
                    available.put(delivery.shipmentItemId(), origin.available());
                }
            }
        }
        var rows = new ArrayList<Activity>();
        for (var item : batch.items()) {
            if (!AfterSaleData.occupies(item) || item.shipmentNo() == null
                    || !item.orderNo().equals(shipments.get(item.shipmentNo()))) {
                continue;
            }
            var origin = batch.origin(item);
            Stock detail = null;
            boolean done = "DONE".equals(item.progress()) || "COMPLETED".equals(item.status());
            if (origin != null && access.visible(origin.delivery())) {
                var all = byNo.get(item.no());
                boolean whole = all.stream().map(batch::origin)
                        .allMatch(o -> o != null && access.visible(o.delivery()));
                var allowed = actions(access, item.status(), List.of(item), batch, whole);
                detail = new Stock(item.type(), item.source(), item.status(), item.progress(), item.reason(),
                        origin.receipt().productName(), origin.receipt().spec(), item.applied(), item.received(), allowed);
            }
            rows.add(new Activity(item.no(), item.id(), item.orderNo(), item.skuCode(), item.kind(), item.createdAt(),
                    item.trackingNo(), done, done ? item.received() : item.applied(), detail));
        }
        return new WarehouseRows(rows, available);
    }
}
