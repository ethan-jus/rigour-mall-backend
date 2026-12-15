package com.rigour.mall.aftersale.api;

public interface WarehouseReturns {
    record Item(String no, String skuCode, boolean completed, int qty, String trackingNo, java.time.Instant time) {}

    /** 只读有明确原配送单的申请，不按订单号推断退回仓。 */
    java.util.List<Item> items(java.util.Set<String> shipmentNos);
}
