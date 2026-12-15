package com.rigour.mall.supply.api;

/**
 * 配送中已分配的订单商品行。
 *
 * @param shipmentId 配送批次内部 ID。
 * @param orderItemId 订单商品明细 ID。
 * @param gift 是否为赠品配送行。
 * @param shippedQty 该配送行实际发货基础件数。
 */
public record OrderDeliveryLine(
        long shipmentId,
        long orderItemId,
        boolean gift,
        int shippedQty) {}
