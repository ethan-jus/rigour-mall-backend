package com.rigour.mall.usecase.finance;

import static org.assertj.core.api.Assertions.assertThat;

import com.rigour.mall.trade.api.OrderReadLine;
import com.rigour.mall.trade.api.SignedGoods;
import com.rigour.mall.trade.api.TradeOrderReads.DeliveryReceipt;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 对照交易的只读回执快照，实购、赠品故意使用同一来源 ID 和 SKU。 */
class InvoiceReceiptsTest {
    private static final Instant FIRST = Instant.parse("2026-12-01T10:00:00Z");
    private static final Instant LAST = FIRST.plusSeconds(30);
    private static final List<OrderReadLine> ITEMS = List.of(item("SALE"), item("GIFT"));
    private static final List<DeliveryReceipt> RECEIPTS = List.of(batch("A", false), batch("B", false));
    private static final SignedGoods.Line SALE = signed("A", 1L, "SALE", 2, 2);
    private static final SignedGoods.Line GIFT = signed("B", 2L, "GIFT", 2, 2);

    @Test
    void differentWarehousesAndSplitGiftsNeedAllReceiptsInAnyOrder() {
        var firstGift = signed("A", 3L, "GIFT", 1, 1);
        var lastGift = signed("B", 4L, "GIFT", 1, 1);
        var evidence = check(RECEIPTS, List.of(lastGift, firstGift, SALE));
        assertThat(evidence.missingGiftReceipt()).isFalse();
        assertThat(evidence.acceptedAt()).isEqualTo(LAST);
        assertThat(check(RECEIPTS, List.of(SALE, lastGift)).missingGiftReceipt()).isTrue();
        assertThat(check(RECEIPTS, List.of(SALE, lastGift, lastGift)).missingGiftReceipt()).isTrue();
        assertThat(check(RECEIPTS, List.of(SALE, firstGift, GIFT)).missingGiftReceipt()).isTrue();
    }

    @Test
    void rejectsShortOrRefusedGiftEvenWhenAnotherBatchWouldMakeUpTheQuantity() {
        var exception = List.of(batch("A", false), batch("B", true));
        // 整行拒收没有实签行，主回执仍带有差异。不能用 A 批次的签收补 B 批次。
        assertThat(check(exception, List.of(SALE, signed("A", 3L, "GIFT", 2, 2))).missingGiftReceipt()).isTrue();
        assertThat(check(exception, List.of(SALE, GIFT)).missingGiftReceipt()).isTrue();
        var shortGift = signed("B", 4L, "GIFT", 1, 2);
        assertThat(check(RECEIPTS, List.of(SALE, signed("A", 3L, "GIFT", 1, 1), shortGift))
                .missingGiftReceipt()).isTrue();
        assertThat(check(RECEIPTS, List.of(SALE, GIFT)).missingGiftReceipt()).isFalse();
    }

    @Test
    void completedOrderWithoutGiftKeepsLegacyRuleButNeverInventsAcceptanceTime() {
        var onlySale = List.of(item("SALE"));
        var at = InvoiceReceipts.acceptedAt(onlySale, List.of(), List.of());
        assertThat(at).isNull();
        assertThat(new InvoiceReceipts.Evidence(onlySale, at).missingGiftReceipt()).isFalse();
        assertThat(check(List.of(), List.of()).missingGiftReceipt()).isTrue();
        assertThat(check(List.of(batch("A", false)), List.of(SALE)).missingGiftReceipt()).isTrue();
        assertThat(check(List.of(batch("B", false)), List.of(GIFT)).missingGiftReceipt()).isTrue();
    }

    private static InvoiceReceipts.Evidence check(List<DeliveryReceipt> batches, List<SignedGoods.Line> lines) {
        return new InvoiceReceipts.Evidence(ITEMS, InvoiceReceipts.acceptedAt(ITEMS, batches, lines));
    }

    private static OrderReadLine item(String kind) {
        return new OrderReadLine(1L, 7L, "样品", null, 2, 2, 2, null, null, kind,
                null, "SKU1", null, null, null, null, null, null, null, null, null, null, null);
    }

    private static DeliveryReceipt batch(String shipment, boolean discrepancy) {
        var time = "A".equals(shipment) ? FIRST : LAST;
        return new DeliveryReceipt("DD1", shipment, "QS" + shipment,
                LocalDateTime.ofInstant(time, ZoneOffset.UTC), discrepancy, true);
    }

    private static SignedGoods.Line signed(String batch, long receiptId, String kind, int signed, int shipped) {
        return new SignedGoods.Line("DD1", batch, "QS" + batch, receiptId, kind, 7L,
                "SKU1", "样品", null, signed, shipped, "A".equals(batch) ? FIRST : LAST);
    }
}
