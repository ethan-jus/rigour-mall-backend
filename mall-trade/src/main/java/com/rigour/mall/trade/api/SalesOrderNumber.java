package com.rigour.mall.trade.api;

import com.rigour.mall.foundation.PrefixedId;

/** 现金订单、账期合同预览和最终写入共用的销售订单编号规则。 */
public final class SalesOrderNumber {
    private static final PrefixedId ORDER = new PrefixedId("DD");

    private SalesOrderNumber() {}

    /**
     * 从服务端已分配的订单主键生成对外编号。
     *
     * @param id 本单正数雪花主键，账期订单使用预结算时保留的主键。
     * @return 大写 DD 加本单主键的十进制表示，不补零。
     */
    public static String fromId(long id) {
        if (id <= 0) {
            throw new IllegalArgumentException("销售订单需要正数雪花 ID");
        }
        return ORDER.format(id);
    }
}
