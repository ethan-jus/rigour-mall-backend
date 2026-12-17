package com.rigour.mall.usecase.trade;

import com.rigour.mall.supply.api.OrderDeliveryLine;

/**
 * 订单内的成交来源行。实购与赠品可以同号，同一 SKU 也能对应不同来源。
 *
 * @param itemKind 来源类型，SALE 实购、GIFT 赠品
 * @param lineId 对应类型的订单明细主键
 */
record OrderLineKey(String itemKind, long lineId) {
    /** 无法唯一确认归属时返回空。新出库拒绝回写，历史详情不推断实际仓。 */
    static OrderLineKey fromDelivery(OrderDeliveryLine line) {
        if (line.giftFlag() == 0 && line.orderGiftId() == null
                && line.orderItemId() != null && line.orderItemId() > 0) {
            return new OrderLineKey("SALE", line.orderItemId());
        }
        if (line.giftFlag() == 1 && line.orderItemId() == null
                && line.orderGiftId() != null && line.orderGiftId() > 0) {
            return new OrderLineKey("GIFT", line.orderGiftId());
        }
        return null;
    }
}
