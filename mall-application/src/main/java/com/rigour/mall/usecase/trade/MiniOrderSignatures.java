package com.rigour.mall.usecase.trade;

import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.identity.api.CheckoutBuyerReads;
import com.rigour.mall.supply.api.OrderDeliveryLine;
import com.rigour.mall.supply.api.OrderDeliveryShipment;
import com.rigour.mall.supply.api.OrderSupplyReads;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderPaymentStage;
import com.rigour.mall.trade.api.OrderWorkflowStatus;
import com.rigour.mall.trade.api.TradeError;
import com.rigour.mall.trade.api.TradeOrderAcceptances;
import com.rigour.mall.trade.api.TradeOrderAcceptances.Acceptance;
import com.rigour.mall.trade.api.TradeOrderAcceptances.AcceptedLine;
import com.rigour.mall.trade.api.TradeOrderAcceptances.Mode;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.trade.api.TradeOrderReads.PendingShipmentLine;
import com.rigour.mall.usecase.trade.MiniOrderDetail.ShipmentLine;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 本人按配送批次明确确认实签件数。员工凭证、物流回执和配送差异各走原流程。 */
@Service
public class MiniOrderSignatures {
    private static final Pattern SHIPMENT = Pattern.compile("PS[1-9][0-9]{0,18}");
    private final TradeOrderReads orders;
    private final TradeOrderAdministration writes;
    private final TradeOrderAcceptances signatures;
    private final CheckoutBuyerReads buyers;
    private final OrderSupplyReads supply;
    private final AdminOrderIdempotency retries;
    private final IdGenerator ids;

    MiniOrderSignatures(TradeOrderReads orders, TradeOrderAdministration writes, TradeOrderAcceptances signatures,
                        CheckoutBuyerReads buyers, OrderSupplyReads supply, AdminOrderIdempotency retries, IdGenerator ids) {
        this.orders = orders;
        this.writes = writes;
        this.signatures = signatures;
        this.buyers = buyers;
        this.supply = supply;
        this.retries = retries;
        this.ids = ids;
    }

    /** 只对本人展示已核实的待签行。一次读取各批次，不以签收时间为空推断能签。 */
    Map<String, List<ShipmentLine>> pending(OrderHead order, List<OrderDeliveryShipment> shipments) {
        if (!open(order)) return Map.of();
        var batches = shipments.stream().filter(MiniOrderSignatures::eligible).toList();
        if (batches.isEmpty()) return Map.of();
        var recorded = orders.pendingShipmentLines(order.orderNo(), batches.stream().map(OrderDeliveryShipment::shipmentNo).toList())
                .stream().collect(Collectors.groupingBy(PendingShipmentLine::shipmentNo));
        var actual = supply.shipmentLines(order.orderNo()).stream().collect(Collectors.groupingBy(OrderDeliveryLine::shipmentId));
        var result = new HashMap<String, List<ShipmentLine>>();
        for (var batch : batches) {
            var lines = reconcile(batch, recorded.get(batch.shipmentNo()), actual.get(batch.id()));
            if (!lines.isEmpty()) result.put(batch.shipmentNo(), lines);
        }
        return result;
    }

    /** 锁序与仓配回写相同。请求号命中时复用原结果，不生成新的签收编号和时间。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void accept(long buyerId, String no, String shipmentNo, long version, String key, List<AcceptedLine> lines) {
        ManageOrderOperations.requireOrderNumber(no);
        if (version < 1 || shipmentNo == null || !SHIPMENT.matcher(shipmentNo).matches()) {
            throw TradeError.RECEIPT_REQUEST_INVALID.exception();
        }
        if (lines == null || lines.isEmpty() || lines.stream().anyMatch(l -> l == null || l.lineId() <= 0
                || !("SALE".equals(l.itemKind()) || "GIFT".equals(l.itemKind()))
                || l.acceptedQty() <= 0 || l.rejectedQty() != 0)) {
            throw TradeError.RECEIPT_QUANTITY_INVALID.exception();
        }
        var submitted = lines.stream().sorted(Comparator.comparing(AcceptedLine::itemKind)
                .thenComparingLong(AcceptedLine::lineId)).toList();
        var buyer = buyers.findActiveBuyer(buyerId);
        if (buyer == null || buyer.userNo() == null || buyer.userNo().isBlank()) {
            throw TradeError.MEMBER_UNAVAILABLE.exception();
        }
        retries.run(buyerId, "MINI_ACCEPT", key, List.of(no, shipmentNo, version, buyer.userNo(), submitted), Boolean.class, () -> {
            var order = writes.lockOrder(no) == null ? null : orders.find(no);
            if (order == null || !no.equals(order.orderNo()) || !buyer.userNo().equals(order.userNo())) {
                throw TradeError.ORDER_INVISIBLE.exception();
            }
            if (order.version() != version || !open(order)) throw TradeError.RECEIPT_ORDER_CHANGED.exception();
            var origin = supply.lockShipmentOrigin(no, shipmentNo);
            if (origin == null) throw TradeError.RECEIPT_BATCH_MISSING.exception();
            var delivery = supply.lockShipmentLines(no, origin.shipmentId());
            var batch = supply.shipments(no).stream().filter(s -> shipmentNo.equals(s.shipmentNo())
                    && origin.shipmentId() == s.id() && eligible(s) && s.shippedAt().equals(origin.shippedAt()))
                    .findFirst().orElseThrow(() -> TradeError.RECEIPT_BATCH_INELIGIBLE.exception());
            var expected = reconcile(batch, orders.pendingShipmentLines(no, List.of(shipmentNo)), delivery);
            if (expected.isEmpty()) throw TradeError.RECEIPT_BATCH_MISMATCH.exception();
            if (submitted.size() != expected.size()) throw TradeError.RECEIPT_LINES_REQUIRED.exception();
            for (int i = 0; i < submitted.size(); i++) {
                var actual = submitted.get(i);
                var line = expected.get(i);
                if (!actual.itemKind().equals(line.itemKind()) || !line.itemId().equals(Long.toString(actual.lineId()))
                        || actual.acceptedQty() != line.shippedQty()) {
                    throw TradeError.RECEIPT_LINES_MISMATCH.exception();
                }
            }
            if (!signatures.recordAcceptance(new Acceptance(no, shipmentNo, "QS" + ids.nextId(), Mode.BUYER_CONFIRM,
                    buyerId, Instant.now(), List.of(), submitted))) throw TradeError.RECEIPT_ALREADY_RECORDED.exception();
            return true;
        });
    }

    private static boolean open(OrderHead order) {
        return order.closedAt() == null && order.completedAt() == null && order.paymentStage() == OrderPaymentStage.RELEASED
                && (order.workflowStatus() == OrderWorkflowStatus.PARTIAL_SHIPPED || order.workflowStatus() == OrderWorkflowStatus.SHIPPED);
    }

    private static boolean eligible(OrderDeliveryShipment batch) {
        return batch.shipmentNo() != null && SHIPMENT.matcher(batch.shipmentNo()).matches()
                && ("SHIPPED".equals(batch.status()) || "DELIVERED".equals(batch.status()))
                && batch.shippedAt() != null && !batch.shippedAt().toInstant(ZoneOffset.UTC).isAfter(Instant.now());
    }

    /** 同一来源可拆成多行出库，仓配汇总须与原交易实发快照逐行一致。 */
    private static List<ShipmentLine> reconcile(OrderDeliveryShipment batch, List<PendingShipmentLine> recorded,
                                                 List<OrderDeliveryLine> delivery) {
        if (recorded == null || delivery == null || recorded.isEmpty() || delivery.isEmpty()) return List.of();
        var quantities = new HashMap<OrderLineKey, Long>();
        for (var line : delivery) {
            var source = OrderLineKey.fromDelivery(line);
            if (source == null || line.shipmentId() != batch.id() || line.shippedQty() <= 0) return List.of();
            quantities.merge(source, (long) line.shippedQty(), Long::sum);
        }
        for (var line : recorded) {
            var qty = quantities.remove(new OrderLineKey(line.itemKind(), line.lineId()));
            if (qty == null || qty != line.shippedQty() || !batch.shippedAt().equals(line.shippedAt())
                    || !batch.shipmentNo().equals(line.shipmentNo())) return List.of();
        }
        if (!quantities.isEmpty()) return List.of();
        return recorded.stream().map(l -> new ShipmentLine(l.itemKind(), Long.toString(l.lineId()), l.shippedQty())).toList();
    }
}
