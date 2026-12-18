package com.rigour.mall.trade.api;

import java.util.List;

public interface SignedGoods {
    record Line(String orderNo, String shipmentNo, String acceptanceNo, long receiptId, String itemKind,
                long sourceId, String skuCode, String productName, String spec, int signedQty,
                int dispatched, java.time.Instant acceptedAt) {}

    /** 只查已限定订单集合的逐行实签，不含超时和物流推断。无可核验的签收行返回空列表。 */
    List<Line> lines(List<String> orders);
}
