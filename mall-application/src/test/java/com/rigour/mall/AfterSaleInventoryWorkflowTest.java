package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.supply.api.AfterSaleInventory;
import com.rigour.mall.supply.api.AfterSaleInventory.Line;
import com.rigour.mall.supply.api.DispatchedGoods;
import com.rigour.mall.supply.api.Inventory;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

class AfterSaleInventoryWorkflowTest extends AdminHttpTestSupport {
    @Autowired AfterSaleInventory returns;
    @Autowired Inventory inventory;
    @Autowired StaffPlatform staff;
    @Autowired TransactionTemplate tx;

    private final Browser admin = new Browser();
    private long actor;

    @BeforeEach
    void login() throws Exception {
        admin.login("developer", BOOTSTRAP, 200);
        actor = staff.access("developer").id();
    }

    @Test
    void returnCommitsOnlyOnceWithOriginalWarehouseAndRealQuantity() throws Exception {
        var delivery = delivery("退货入库仓");
        var line = new Line("SH99001", 99101, delivery, 3);
        tx.executeWithoutResult(status -> {
            assertThat(returns.receive(line, false, actor)).isTrue();
            status.setRollbackOnly();
        });
        assertThat(snapshot(delivery).lots()).isEmpty();
        assertThat(returns.completed(line, false)).isFalse();

        receive(line, false, true);
        receive(line, false, true);
        assertThat(returns.completed(line, false)).isTrue();
        assertThat(returns.completed(line, true)).isFalse();
        assertBalance(delivery, 3, 0);
        var result = snapshot(delivery);
        assertThat(result.lots()).singleElement().satisfies(lot -> {
            assertThat(lot.sourceNo()).isEqualTo("SH99001");
            assertThat(lot.sourceItemId()).isEqualTo("99101");
            assertThat(lot.originalQty()).isEqualTo(3);
            assertThat(lot.inputUnit()).isEqualTo("PIECE");
            assertThat(lot.packQty()).isEqualTo(12);
        });
        assertThat(result.ledger()).extracting(Inventory.Entry::bizType).containsExactly("AFTERSALE_IN");
        var other = delivery("退货异仓");
        for (var invalid : List.of(new Line("SH99001", 99101, delivery, 2), new Line("SH99001", 99101, other, 3))) {
            assertThat(returns.completed(invalid, false)).isFalse();
            assertThatThrownBy(() -> tx.executeWithoutResult(status -> returns.receive(invalid, false, actor)))
                    .isInstanceOf(BizException.class);
        }
        assertThat(snapshot(other).lots()).isEmpty();
        assertBalance(delivery, 3, 0);
    }

    @Test
    void exchangeWaitsForOtherLotsAndDeductsOnlyItsOwnReservations() throws Exception {
        var here = delivery("换货原仓");
        var other = delivery("换货异仓");
        var sale = new Line("SH99002", 99102, here, 3);
        var gift = new Line("SH99002", 99103, new DispatchedGoods.Line(here.orderNo(), here.shipmentNo(), 2,
                "GIFT", here.sourceId(), here.skuCode(), 1, here.warehouseId(), here.unitId(),
                here.warehouseName(), true, here.skuId()), 1);
        var legacy = new Line("SH99009", 99109, here, 2);
        var candidates = List.of(sale, gift, legacy);
        assertThat(returns.reservedItems(List.of())).isEmpty();
        supply(here, 1, "before");
        supply(other, 10, "another");
        receive(sale, true, false);
        receive(gift, true, false);
        assertBalance(here, 4, 1);
        assertBalance(other, 10, 0);
        assertThat(returns.reserved(sale)).isFalse();
        assertThat(returns.reservedItems(candidates)).isEmpty();
        assertThatThrownBy(() -> ship(sale)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> ship(gift)).isInstanceOf(BizException.class);
        assertThat(returns.completed(sale, true)).isFalse();

        supply(here, 3, "after");
        assertThat(reserve(sale)).isTrue();
        assertThat(reserve(sale)).isTrue();
        assertThat(reserve(gift)).isTrue();
        assertThat(returns.reserved(sale)).isTrue();
        assertThat(returns.reserved(gift)).isTrue();
        assertThat(returns.reservedItems(candidates)).containsExactlyInAnyOrder(sale.itemId(), gift.itemId());
        assertThat(returns.shippedItems(candidates)).isEmpty();
        assertThat(returns.reservedItems(List.of(new Line("SH99002", 99102, other, 3)))).isEmpty();
        assertBalance(here, 4, 4);
        ship(sale);
        ship(sale);
        assertBalance(here, 4, 1);
        assertThat(returns.reserved(sale)).isFalse();
        assertThat(returns.completed(sale, true)).isTrue();
        assertThat(returns.completed(gift, true)).isFalse();
        assertThat(returns.reserved(gift)).isTrue();
        assertThat(returns.reservedItems(candidates)).containsExactly(gift.itemId());
        assertThat(returns.shippedItems(candidates)).containsExactly(sale.itemId());
        assertThatThrownBy(() -> reserve(sale)).isInstanceOf(BizException.class);
        ship(gift);
        assertThat(returns.shippedItems(candidates)).containsExactlyInAnyOrder(sale.itemId(), gift.itemId());
        assertBalance(here, 4, 0);
        var result = snapshot(here);
        assertThat(result.lots()).filteredOn(lot -> "AFTERSALE_IN".equals(lot.sourceType()))
                .extracting(Inventory.Lot::remainingQty).containsExactlyInAnyOrder(1, 3);
        assertThat(result.ledger()).filteredOn(e -> "SH99002-99102".equals(e.bizNo()))
                .extracting(Inventory.Entry::deltaReserved).containsExactlyInAnyOrder(1, 2, -1, -2);

        jdbc.update("""
                UPDATE supply_inventory_ledger SET deleted = 1
                WHERE biz_no = 'SH99002-99102' AND biz_type = 'EXCHANGE_DEDUCT' AND delta_reserved = -1
                """);
        assertThat(returns.completed(sale, true)).isFalse();
        assertThat(returns.reserved(sale)).isFalse();
        assertThatThrownBy(() -> ship(sale)).isInstanceOf(BizException.class);
        assertThat(returns.completed(gift, true)).isTrue();
        assertThat(returns.shippedItems(candidates)).containsExactly(gift.itemId());
    }

    @Test
    void exchangeRejectsReturnedStockAfterRoundTripTransfer() throws Exception {
        var here = delivery("换货调拨原仓");
        var other = delivery("换货调拨中转仓");
        var line = new Line("SH99004", 99105, here, 1);
        receive(line, true, false);
        transfer(here, other, "out");
        var returned = transfer(other, here, "back");
        assertThat(returned.sourceType()).isEqualTo("TRANSFER_IN");
        assertBalance(here, 1, 0);
        assertThat(reserve(line)).as("调拨两次回到本仓的原退件不能用于同单补发").isFalse();
        assertBalance(here, 1, 0);

        supply(other, 1, "fresh");
        var fresh = transfer(other, here, "replenish");
        assertThat(reserve(line)).isTrue();
        assertThat(snapshot(here).ledger()).filteredOn(e -> "EXCHANGE_RESERVE".equals(e.bizType()))
                .extracting(Inventory.Entry::lotId).containsExactly(fresh.id());
        // 模拟旧版已错误预占回流批次，列表、补发和结案需要独立复核。
        changeExchangeLot(returned);
        assertThat(returns.reservedItems(List.of(line))).isEmpty();
        assertThatThrownBy(() -> ship(line)).isInstanceOf(BizException.class);
        assertBalance(here, 1, 1);
        changeExchangeLot(fresh);
        ship(line);
        assertThat(returns.completed(line, true)).isTrue();
        changeExchangeLot(returned);
        assertThat(returns.completed(line, true)).isFalse();
    }

    private void changeExchangeLot(Inventory.Lot lot) {
        jdbc.update("""
                UPDATE supply_inventory_ledger SET lot_id = ?
                WHERE biz_no = 'SH99004-99105' AND biz_type IN ('EXCHANGE_RESERVE', 'EXCHANGE_DEDUCT')
                """, lot.id());
    }

    private Inventory.Lot transfer(DispatchedGoods.Line from, DispatchedGoods.Line to, String key) {
        var units = Set.of(from.unitId(), to.unitId());
        var lot = snapshot(from).lots().stream().filter(item -> item.remainingQty() == 1).findFirst().orElseThrow();
        var dispatch = new Inventory.Dispatch(Long.parseLong(lot.id()), lot.version(), 1);
        var shipment = new Inventory.Shipment(to.warehouseId(), "测试物流", key, null, List.of(), List.of(dispatch));
        var no = inventory.dispatch(new Inventory.Operator(actor, units, "send-" + key), from.warehouseId(), shipment);
        var order = snapshot(to).transfers().stream().filter(t -> no.equals(t.header().transferNo()))
                .findFirst().orElseThrow();
        var inspection = new Inventory.Inspection(null, order.items().getFirst().id(), 1, 0, 0, 0, null);
        var receipt = inventory.inspect(new Inventory.Operator(actor, units, "accept-" + key),
                Long.parseLong(order.header().id()), order.header().version(), List.of(inspection), List.of());
        return snapshot(to).lots().stream().filter(item -> receipt.equals(item.sourceNo())).findFirst().orElseThrow();
    }

    @Test
    void receiptReplenishesPendingOrdersAndCannotSubstituteForMissingExchangeEvidence() throws Exception {
        var here = delivery("待补订单仓");
        var line = new Line("SH99003", 99104, here, 3);
        jdbc.update("""
                INSERT INTO supply_fulfillment_task (id, task_no, order_no, warehouse_id, status)
                VALUES (99201, 'CK99201', 'DD99201', ?, 'PENDING')
                """, here.warehouseId());
        jdbc.update("""
                INSERT INTO supply_fulfillment_line
                    (id, task_id, item_kind, source_line_id, sku_id, sku_code, product_name, quantity)
                VALUES (99202, 99201, 'SALE', 99203, 8101, 'CHECK-A', '待补订单', 2)
                """);
        assertThat(returns.reserved(line)).isFalse();
        assertThatThrownBy(() -> reserve(line)).isInstanceOf(BizException.class);
        receive(line, true, false);
        assertBalance(here, 1, 2);
        assertThat(jdbc.queryForObject("SELECT reserved_qty FROM supply_fulfillment_line WHERE id=99202",
                Integer.class)).isEqualTo(2);
        assertThat(reserve(line)).isFalse();
        assertThatThrownBy(() -> ship(line)).isInstanceOf(BizException.class);
        assertBalance(here, 1, 2);
    }

    private DispatchedGoods.Line delivery(String name) throws Exception {
        long warehouse = warehouse(admin, name).get("id").asLong();
        long unit = jdbc.queryForObject("SELECT iam_unit_id FROM supply_warehouse WHERE id=?", Long.class, warehouse);
        return new DispatchedGoods.Line("DD99000", "SHIP99000", 1, "SALE", 1, "CHECK-A", 5, warehouse,
                unit, name, true, 8101);
    }

    private void supply(DispatchedGoods.Line delivery, int qty, String key) {
        var operator = new Inventory.Operator(actor, Set.of(delivery.unitId()), key);
        inventory.receive(operator, delivery.warehouseId(),
                List.of(new Inventory.Input(delivery.skuId(), "PIECE", qty, 12)), "换货补货");
    }

    private void receive(Line line, boolean exchange, boolean ready) {
        tx.executeWithoutResult(status -> assertThat(returns.receive(line, exchange, actor)).isEqualTo(ready));
    }

    private boolean reserve(Line line) {
        return tx.execute(status -> returns.reserve(line, actor));
    }

    private void ship(Line line) {
        tx.executeWithoutResult(status -> returns.ship(line, actor));
    }

    private Inventory.Snapshot snapshot(DispatchedGoods.Line delivery) {
        return inventory.snapshot(Set.of(delivery.unitId()), delivery.warehouseId());
    }

    private void assertBalance(DispatchedGoods.Line delivery, int available, int reserved) {
        var result = snapshot(delivery);
        assertThat(result.balances()).singleElement().satisfies(balance -> {
            assertThat(balance.availableQty()).isEqualTo(available);
            assertThat(balance.reservedQty()).isEqualTo(reserved);
            assertThat(balance.inTransitQty()).isZero();
        });
        assertThat(result.lots().stream().mapToInt(Inventory.Lot::remainingQty).sum()).isEqualTo(available);
    }
}
