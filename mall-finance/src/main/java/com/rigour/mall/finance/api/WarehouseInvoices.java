package com.rigour.mall.finance.api;

public interface WarehouseInvoices {
    record Request(String no, java.time.Instant appliedAt) {}

    /** 仅返回指定履约订单的申请单号和时间，不含金额、抬头与税号。 */
    java.util.List<Request> pending(java.util.Set<String> orderNos);
}
