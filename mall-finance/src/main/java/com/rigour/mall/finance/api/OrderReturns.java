package com.rigour.mall.finance.api;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** 销售退货的分摊和清算记录。写入方须在同一事务内先锁销售订单，再锁原应收。 */
public interface OrderReturns {
    /** 原路退款当前尝试。渠道回查必须以原商户退款号及当前轮次为准。 */
    record Dispatch(long id, String orderNo, String refundNo, String paymentNo, BigDecimal amount,
                    String status, int attemptNo, boolean queryOnly) {
        public Dispatch(long id, String orderNo, String refundNo, String paymentNo, BigDecimal amount,
                        String status, int attemptNo) {
            this(id, orderNo, refundNo, paymentNo, amount, status, attemptNo, false);
        }
    }

    List<Dispatch> pendingRefunds(long after);

    /** 重投仅携带关联号，金额、库存与账款在原清算流程重新核验。 */
    record Posting(long id, String orderNo, String afterSaleNo, int retries, long version) {}

    /** 持原单锁按售后单复核，赠品补收不重复登记，也不重置历史状态。 */
    boolean postingExists(String orderNo, String afterSaleNo);

    /** 只读。限定一个已授权订单和本次待核对的退货单，返回明确转人工的售后编号。 */
    List<String> reviewPostings(String orderNo, List<String> afterSaleNos);

    int enqueue(long id, String orderNo, String afterSaleNo);

    List<Posting> duePostings();

    int resolve(Posting task, String status);

    int posted(String orderNo, String afterSaleNo);

    /** 财务调减或原路退款。退款凭据只在服务间传递。 */
    record Entry(long id, String orderNo, String afterSaleNo, String receivableNo, String kind,
                 BigDecimal amount, String status, String refundNo, String paymentNo, String channelNo,
                 String refundStatus, BigDecimal refundAmount, LocalDateTime refundedAt,
                 Integer attemptNo, String attemptStatus, LocalDateTime notifiedAt, String failureCode) {
        /** 新建时关联的渠道结果及轮次尚未产生。 */
        public Entry(long id, String orderNo, String afterSaleNo, String receivableNo, String kind,
                     BigDecimal amount, String status, String refundNo, String paymentNo, String channelNo,
                     String refundStatus, BigDecimal refundAmount) {
            this(id, orderNo, afterSaleNo, receivableNo, kind, amount, status, refundNo, paymentNo, channelNo,
                    refundStatus, refundAmount, null, null, null, null, null);
        }
    }
    /** 每次实际处理的商品基础件数及分摊额。 */
    record Part(long id, String orderNo, String afterSaleNo, long itemId, int priceVersion,
                int quantity, BigDecimal amount) {}
    /** 原支付任务，金额以人民币元表示。 */
    record Payment(long id, String number, String channelNo, Integer priceVersion, BigDecimal amount, LocalDateTime paidAt) {}

    /** 按原单读取全部未删除调整，含在途。 */
    List<Entry> entries(String orderNo);

    /** 按原单读取全部有效分摊行。 */
    List<Part> parts(String orderNo);

    /** 核对原始支付，退款中的原支付仍应可追溯。 */
    List<Payment> payments(String orderNo);

    /** 按商户退款单号定位所属订单，供退款回调反查；不存在时返回空。 */
    String findOrderNoByRefund(String refundNo);

    /** 必须没有无法归到已知调整的支付退款或分期应收。 */
    boolean unresolved(String orderNo);

    /** 新增分摊行，返回写入行数。 */
    int addPart(Part part);

    /** 新增财务调整，返回写入行数。 */
    int addEntry(Entry entry);

    /** 建立待退款任务，同一 TK 用于对外幂等。 */
    int reserve(long id, Entry entry);

    /** 仅冲减未收款的净应收。 */
    int reduce(Entry entry, long version);

    /** 保留每轮渠道尝试，使用相同退款单号，不能重新建立退款。 */
    int startAttempt(long id, String refundNo, int attemptNo);

    /** 仅在回执条件更新未命中时查证。三个时刻均为数据库 UTC，上一笔通知时间可为空。 */
    record ReceiptWindow(LocalDateTime startedAt, LocalDateTime notifiedAt, LocalDateTime databaseNow) {}

    /** 按商户退款单号及原轮次定位，缺少有效记录时返回空。不得用于绕过写入校验。 */
    ReceiptWindow receiptWindow(String refundNo, int attemptNo);

    /** 锁定本次尝试结果，同轮次只允许待处理到处理中或终态的单向推进。 */
    int recordAttempt(Entry entry, int attemptNo, String status, String failureCode, LocalDateTime time);

    /** 更新渠道处理状态，成功出款必须走 complete 同步完成财务调整。 */
    int changeStatus(Entry entry, String status);

    /** 落原路退款成功凭据，同时标记调整已完成。 */
    int complete(Entry entry, String channelNo, LocalDateTime refundedAt);
}
