package com.rigour.mall.usecase.aftersale;

import com.rigour.mall.aftersale.api.AfterSaleCases;
import com.rigour.mall.aftersale.api.AfterSaleCases.Event;
import com.rigour.mall.aftersale.api.AfterSaleCases.Item;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.supply.api.AfterSaleInventory;
import com.rigour.mall.supply.api.AfterSaleInventory.Line;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.usecase.aftersale.AfterSaleData.Batch;
import com.rigour.mall.usecase.finance.returns.AfterSaleSettlement;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 进度仅作展示，授权销售结案前须重新核实实物与财务记录。 */
@Service
class AfterSaleFulfillment {
    private final AfterSaleCases cases;
    private final AfterSaleData data;
    private final TradeOrderAdministration orders;
    private final AfterSaleInventory inventory;
    private final AfterSaleSettlement settlement;

    AfterSaleFulfillment(AfterSaleCases cases, AfterSaleData data, TradeOrderAdministration orders,
                         AfterSaleInventory inventory, AfterSaleSettlement settlement) {
        this.cases = cases;
        this.data = data;
        this.orders = orders;
        this.inventory = inventory;
        this.settlement = settlement;
    }

    private static boolean valid(Item item, Batch batch) {
        var origin = batch.origin(item);
        return origin != null && item.approved() > 0 && item.approved() == item.applied()
                && item.approved() <= origin.receipt().signedQty();
    }

    static Line line(Item item, Batch batch) {
        if (!valid(item, batch)) {
            throw BizException.stateConflict("售后明细与原签收数量不符");
        }
        return new Line(item.no(), item.id(), batch.origin(item).delivery(), item.approved());
    }

    Set<Long> receivedItems(List<Item> items, Batch batch) {
        var lines = items.stream().filter(i -> valid(i, batch) && i.received() == i.approved())
                .map(i -> line(i, batch)).toList();
        return inventory.receivedItems(lines);
    }

    Set<Long> readyToShip(AfterSaleAccess access, List<Item> items, Batch batch) {
        var candidates = items.stream().filter(i -> "RESEND".equals(i.progress()) && "EXCHANGE".equals(i.type())
                && "INSPECTING".equals(i.status()) && valid(i, batch) && i.received() == i.approved()
                && access.visible(batch.origin(i).delivery()) && access.warehouse("Ship", batch.origin(i).delivery()))
                .map(i -> line(i, batch)).toList();
        return inventory.reservedItems(candidates);
    }

    /** 同一售后单的补发证据一次读取，避免在持有交易锁时逐行查流水。 */
    Set<Long> sent(List<Item> items, Batch batch) {
        var candidates = items.stream().filter(i -> "EXCHANGE".equals(i.type()) && "SENT".equals(i.progress())
                && "INSPECTING".equals(i.status()) && valid(i, batch) && i.received() == i.approved()).toList();
        if (candidates.isEmpty()) {
            return Set.of();
        }
        var events = cases.events(candidates.getFirst().no());
        var lines = candidates.stream().filter(i -> evidence(events, i, "EXCHANGE_SHIP"))
                .map(i -> line(i, batch)).toList();
        return inventory.shippedItems(lines);
    }

    private static boolean evidence(List<Event> events, Item item, String stage) {
        var matches = events.stream().filter(e -> stage.equals(e.stage()) && Long.valueOf(item.id()).equals(e.itemId()))
                .toList();
        if (matches.size() != 1) {
            return false;
        }
        var event = matches.getFirst();
        if (!Integer.valueOf(item.approved()).equals(event.quantity()) || event.operator() == null) {
            return false;
        }
        return switch (stage) {
            case "WAREHOUSE_CHECK" -> "QUALIFIED".equals(event.quality());
            case "EXCHANGE_SHIP" -> "SELF".equals(event.mode()) || "EXPRESS".equals(event.mode())
                    && event.trackingNo() != null && !event.trackingNo().isBlank();
            case "EXCHANGE_RECEIPT" -> event.remark() != null && !event.remark().isBlank();
            default -> false;
        };
    }

    boolean fulfilled(List<Item> items, Batch batch) {
        if (items.isEmpty() || items.stream().anyMatch(i -> !"DONE".equals(i.progress())
                || !"INSPECTING".equals(i.status()) || i.received() != i.approved() || !valid(i, batch))) {
            return false;
        }
        var first = items.getFirst();
        boolean exchange = "EXCHANGE".equals(first.type());
        var events = cases.events(first.no());
        if (!exchange && receivedItems(items, batch).size() != items.size()) {
            return false;
        }
        if (exchange) {
            var shipped = inventory.shippedItems(items.stream().map(i -> line(i, batch)).toList());
            if (shipped.size() != items.size()) {
                return false;
            }
            var photos = cases.files(first.no()).stream().filter(f -> "EXCHANGE_SHIP".equals(f.stage()))
                    .map(AfterSaleCases.Evidence::eventId).toList();
            if (events.stream().anyMatch(e -> "EXCHANGE_SHIP".equals(e.stage()) && !photos.contains(e.id()))) {
                return false;
            }
        }
        for (var item : items) {
            if (!evidence(events, item, "WAREHOUSE_CHECK")
                    || exchange && (!evidence(events, item, "EXCHANGE_SHIP")
                            || !evidence(events, item, "EXCHANGE_RECEIPT"))) {
                return false;
            }
        }
        return true;
    }

    Map<String, AfterSaleSettlement.Result> statuses(String orderNo) {
        return settlement.statuses(orderNo);
    }

    record Received(String orderNo, String no) {}

    /** 核收事务释放订单锁后另起事务。多仓的最后一行提交后才允许清算。 */
    @Transactional(isolation = Isolation.READ_COMMITTED, propagation = Propagation.REQUIRES_NEW)
    public void post(Received event) {
        if (orders.lockOrder(event.orderNo()) == null) {
            throw AfterSaleAccess.missing();
        }
        var batch = data.load(List.of(event.orderNo()));
        var items = batch.items().stream().filter(i -> event.no().equals(i.no())).toList();
        if (fulfilled(items, batch) && "RETURN_REFUND".equals(items.getFirst().type())) {
            settlement.settle(event.orderNo(), event.no());
        }
    }

    void settle(String orderNo, String no) {
        settlement.settle(orderNo, no);
    }

    void verifyClose(String orderNo, String no) {
        settlement.verifyClose(orderNo, no);
    }
}
