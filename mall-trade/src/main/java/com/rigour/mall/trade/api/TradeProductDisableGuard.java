package com.rigour.mall.trade.api;

/** 商品主档停用前的交易校验。由应用层编排，调用方负责授权，接口不返回其他买家的订单资料。 */
public interface TradeProductDisableGuard {
    /**
     * 只读预检，结果只供页面提示，不授权后续停用。
     *
     * @param productCode 商品主档编码，不能使用货架编号、SKU 或名称。空值、首尾空白及超长编码会被拒绝。
     * @return 存在至少一笔未删除的待支付现金订单实购该商品时为 true。
     */
    boolean hasPendingCashOrder(String productCode);

    /**
     * 提交停用时重新检查。调用方必须先在同一 READ_COMMITTED 写事务中独占锁定商品主档，
     * 再传入锁定行的稳定编码，并持锁至停用完成。没有事务、隔离级别不符或发现待付实购行时拒绝继续。
     *
     * @param productCode 已锁定商品主档的编码，格式要求同预检。
     */
    void requireNoPendingCashOrder(String productCode);
}
