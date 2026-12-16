package com.rigour.mall.supply.api;

/**
 * 配送中已分配的订单商品行。
 *
 * @param shipmentId 配送批次内部 ID。
 * @param orderItemId 实购商品明细 ID，随单赠品可为空。
 * @param gift 是否为赠品配送行。
 * @param shippedQty 该配送行实际发货基础件数。
 */
public record OrderDeliveryLine(
        long shipmentId,
        Long orderItemId,
        boolean gift,
        int shippedQty) {}
