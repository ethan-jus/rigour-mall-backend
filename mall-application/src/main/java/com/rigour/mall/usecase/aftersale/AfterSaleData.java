package com.rigour.mall.usecase.aftersale;

import com.rigour.mall.aftersale.api.AfterSaleCases;
import com.rigour.mall.aftersale.api.AfterSaleCases.Item;
import com.rigour.mall.supply.api.DispatchedGoods;
import com.rigour.mall.trade.api.SignedGoods;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** 在同一事务中批量核对交易、仓配和售后。授权前不得将原始集合交给调用端。 */
@Component
class AfterSaleData {
    record Key(String orderNo, String shipmentNo, String kind, long sourceId, String skuCode) {}
    record Origin(SignedGoods.Line receipt, DispatchedGoods.Line delivery, int available) {}
    record Batch(List<Item> items, Map<Long, Origin> origins) {
        Origin origin(Item item) {
            var origin = origins.get(item.receiptId());
            if (origin == null) {
                return null;
            }
            var r = origin.receipt();
            return r.orderNo().equals(item.orderNo()) && r.shipmentNo().equals(item.shipmentNo())
                    && r.itemKind().equals(item.kind()) && r.sourceId() == item.sourceId()
                    && r.skuCode().equals(item.skuCode()) ? origin : null;
        }
    }

    private final AfterSaleCases cases;
    private final SignedGoods signed;
    private final DispatchedGoods dispatched;

    AfterSaleData(AfterSaleCases cases, SignedGoods signed, DispatchedGoods dispatched) {
        this.cases = cases;
        this.signed = signed;
        this.dispatched = dispatched;
    }

    Batch load(List<String> orders) {
        var items = cases.items(orders);
        var deliveries = dispatched.lines(orders).stream().collect(Collectors.groupingBy(d ->
                new Key(d.orderNo(), d.shipmentNo(), d.itemKind(), d.sourceId(), d.skuCode())));
        var receipts = signed.lines(orders).stream().collect(Collectors.groupingBy(r ->
                new Key(r.orderNo(), r.shipmentNo(), r.itemKind(), r.sourceId(), r.skuCode())));
        var held = items.stream().filter(AfterSaleData::occupies)
                .collect(Collectors.groupingBy(Item::orderNo));
        Map<Long, Origin> origins = new HashMap<>();
        for (var entry : receipts.entrySet()) {
            var rows = deliveries.get(entry.getKey());
            if (rows == null || rows.size() != 1 || entry.getValue().size() != 1) {
                continue;
            }
            var receipt = entry.getValue().getFirst();
            var delivery = rows.getFirst();
            if (receipt.dispatched() == delivery.quantity()) {
                var used = held.getOrDefault(receipt.orderNo(), List.of());
                origins.put(receipt.receiptId(), new Origin(receipt, delivery, available(receipt, used)));
            }
        }
        return new Batch(items, origins);
    }

    static boolean occupies(Item item) {
        return !"REJECTED".equals(item.status()) && !"CANCELLED".equals(item.status());
    }

    static int available(SignedGoods.Line receipt, List<Item> held) {
        long remaining = receipt.signedQty();
        for (var item : held) {
            if (Objects.equals(item.receiptId(), receipt.receiptId())) {
                remaining -= item.applied();
            } else if (item.receiptId() == null && item.sourceId() == receipt.sourceId()
                    && (item.shipmentNo() == null || item.shipmentNo().equals(receipt.shipmentNo()))) {
                // 旧单不能准确归属到实签明细，冻结可能受影响的行，避免重复申请。
                return 0;
            }
        }
        return (int) Math.max(0, remaining);
    }
}
