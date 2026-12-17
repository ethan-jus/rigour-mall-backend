package com.rigour.mall.supply.api;

/**
 * 配送中已分配的订单商品行。
 *
 * @param shipmentId 配送批次内部 ID。
 * @param orderItemId 实购来源行 ID，仅实购行填写。
 * @param orderGiftId 赠品来源行 ID，仅赠品行填写，历史数据可能缺失。
 * @param giftFlag 配送单原始赠品标志，0 实购、1 赠品，其他值无效。
 * @param shippedQty 该配送行实际发货基础件数。
 */
public record OrderDeliveryLine(
        long shipmentId,
        Long orderItemId,
        Long orderGiftId,
        int giftFlag,
        int shippedQty) {}
