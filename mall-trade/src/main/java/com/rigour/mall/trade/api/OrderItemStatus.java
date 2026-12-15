package com.rigour.mall.trade.api;

/** 订单明细商品状态，对应 trade_order_item_status，售后进度优先于物流进度。 */
public enum OrderItemStatus {
    /** 放行后尚无出库记录。 */
    PENDING_OUTBOUND,
    /** 已有出库数量，尚未全部签收。 */
    PENDING_SIGN,
    /** 订购数量已全部签收。 */
    SIGNED,
    /** 关联的退货或换货仍在处理中。 */
    PENDING_AFTER_SALE,
    /** 关联退换货已办结且没有其他在途售后。 */
    AFTER_SALE_COMPLETED
}
