package com.rigour.mall.usecase.finance;

import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderReadLine;
import com.rigour.mall.trade.api.SignedGoods;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.trade.api.TradeOrderReads.DeliveryReceipt;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** 只用交易签收事实。历史主单完成、物流送达或分仓出库均不能替代赠品逐行签收回执。 */
@Component
final class InvoiceReceipts {
    private final TradeOrderReads orders;
    private final SignedGoods signedGoods;

    InvoiceReceipts(TradeOrderReads orders, SignedGoods signedGoods) {
        this.orders = orders;
        this.signedGoods = signedGoods;
    }

    record Evidence(List<OrderReadLine> items, Instant acceptedAt) {
        /** 无赠品的历史单沿用既有完成判据。含赠品时必须能还原实购和赠品最后一次有效签收。 */
        boolean missingGiftReceipt() {
            return acceptedAt == null && items.stream().anyMatch(i -> "GIFT".equals(i.itemKind()));
        }
    }

    /** 每批仅查一次成交行、回执和实签。候选明细与资格共用同一份证据。 */
    Map<String, Evidence> read(List<OrderHead> heads) {
        if (heads.isEmpty()) {
            return Map.of();
        }
        var numbers = heads.stream().map(OrderHead::orderNo).toList();
        var goods = orders.linesByOrders(heads.stream().map(OrderHead::id).toList()).stream()
                .collect(Collectors.groupingBy(OrderReadLine::orderId));
        var receipts = orders.deliveryReceipts(numbers).stream().collect(Collectors.groupingBy(DeliveryReceipt::orderNo));
        var signed = signedGoods.lines(numbers).stream().collect(Collectors.groupingBy(SignedGoods.Line::orderNo));
        var result = new HashMap<String, Evidence>();
        for (var head : heads) {
            var items = goods.getOrDefault(head.id(), List.of());
            var no = head.orderNo();
            result.put(no, new Evidence(items, acceptedAt(items, receipts.getOrDefault(no, List.of()),
                    signed.getOrDefault(no, List.of()))));
        }
        return result;
    }

    /** 同号实购与赠品分开累计；同一行分多批配送时，一批有异常就不能以其他批次凑数。 */
    static Instant acceptedAt(List<OrderReadLine> items, List<DeliveryReceipt> receipts, List<SignedGoods.Line> signed) {
        if (receipts.isEmpty() || items.stream().noneMatch(item -> "SALE".equals(item.itemKind()))) {
            return null;
        }
        record Key(String kind, long id) {}
        var quantities = new HashMap<Key, Long>();
        var batches = new HashMap<String, String>();
        var receiptIds = new HashSet<Long>();
        Instant last = null;
        for (var line : signed) {
            if (line.signedQty() <= 0 || line.signedQty() != line.dispatched() || line.acceptedAt() == null
                    || line.acceptanceNo() == null || line.acceptanceNo().isBlank() || !receiptIds.add(line.receiptId())) {
                return null;
            }
            var previous = batches.putIfAbsent(line.shipmentNo(), line.acceptanceNo());
            if (previous != null && !previous.equals(line.acceptanceNo())) {
                return null;
            }
            quantities.merge(new Key(line.itemKind(), line.sourceId()), (long) line.signedQty(), Long::sum);
            if (last == null || line.acceptedAt().isAfter(last)) {
                last = line.acceptedAt();
            }
        }
        if (batches.size() != receipts.size() || quantities.size() != items.size()) {
            return null;
        }
        for (var receipt : receipts) {
            if (receipt.discrepancy() || !receipt.hasDetails() || receipt.acceptanceNo() == null
                    || !receipt.acceptanceNo().equals(batches.remove(receipt.shipmentNo()))) {
                return null;
            }
        }
        for (var item : items) {
            var quantity = quantities.remove(new Key(item.itemKind(), item.id()));
            if (quantity == null || quantity != item.quantity()) {
                return null;
            }
        }
        return last;
    }
}
