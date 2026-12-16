package com.rigour.mall.trade.api;

/**
 * 按订单归集的下单默认仓。一个混合订单可包含多个仓。
 * @param orderNo 销售订单号
 * @param warehouseCode 商品或赠品的默认发货仓编码
 * @param pending 该仓是否还有未发完的商品或赠品
 */
public record OrderDefaultWarehouse(String orderNo, String warehouseCode, boolean pending) {}
