package com.rigour.mall.finance.api;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 商城现金支付流水（finance_payment_txn）读写入口。
 * 金额单位为人民币元；写入与状态转换须在已锁定订单的写事务内调用。
 */
public interface PaymentTransactions {
    String CHANNEL_WECHAT = "WECHAT";
    String CURRENCY_CNY = "CNY";
    String STATUS_PENDING = "PENDING";
    String STATUS_SUCCEEDED = "SUCCEEDED";
    String STATUS_CLOSED = "CLOSED";
    String STATUS_FAILED = "FAILED";
    String STATUS_RECONCILE_NEEDED = "RECONCILE_NEEDED";

    /** 支付流水快照。paidAt 为渠道到账时间（UTC），未到账时为空。 */
    record Txn(long id, String txnNo, String orderNo, String channel, String channelTxnNo, Integer priceVersion,
               BigDecimal amount, String status, LocalDateTime paidAt, long version) {}

    /** 新建待支付流水；主键与 ZF 业务单号由调用方按同一雪花 ID 生成。 */
    record NewTxn(long id, String txnNo, String orderNo, String channel, String currency, int priceVersion,
                  BigDecimal amount, LocalDateTime repaymentExpireAt) {}

    /** 仅新账期还款有支付窗口。 */
    LocalDateTime repaymentExpiry(String txnNo);

    /** 轮询超过支付窗口的待查还款和到账未核销流水。 */
    List<Txn> expiredRepayments(long afterId, int limit);

    /** 按订单号读取全部流水（任意状态、任意版本），按主键升序。 */
    List<Txn> all(String orderNo);

    /** 按商户支付流水号读取，未找到或格式非法时为空。 */
    Txn find(String txnNo);

    /** 锁定指定订单下的流水（任意状态），用于条件状态转换。 */
    Txn lock(String orderNo, String txnNo);

    /** 查询占用渠道交易号的流水，用于识别重复到账。 */
    Txn findOccupant(String channel, String channelTxnNo);

    /** 登记待支付流水，返回写入行数。 */
    int insert(NewTxn txn);

    /** 待支付/已关闭/失败流水转为成功，写入渠道交易号与到账时间。 */
    int claim(long id, String orderNo, String txnNo, String channelTxnNo, LocalDateTime paidAt);

    /** 待支付流水转为关闭。 */
    int close(String orderNo, String txnNo);

    /** 待支付流水转为失败。 */
    int fail(String orderNo, String txnNo);

    /** 未成功流水转人工核对。 */
    int markReconcile(String orderNo, String txnNo);

    /** 已成功流水因收尾异常转人工核对。 */
    int reconcileSucceeded(String orderNo, String txnNo);
}
