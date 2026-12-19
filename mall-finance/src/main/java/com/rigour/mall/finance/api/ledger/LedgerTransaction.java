package com.rigour.mall.finance.api.ledger;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 商城在线支付核对记录。待对账或已退款等异常交易仅供拦截，不能作为收款依据。
 *
 * @param orderNo 商户销售订单号。
 * @param transactionNo 渠道流水号，按原支付记录核验。
 * @param channel 渠道编码。
 * @param amount 渠道记录金额，仅通过核验后可按人民币使用。
 * @param pricingVersion 原支付绑定的订单报价版本。
 * @param paidAt 支付渠道到账时间，UTC。
 * @param checkedAt 本次读取的数据库 UTC 时间，只用于核验，不落库。
 * @param verified 有效人民币到账且未涉及退款或冲突核销，仍须核对订单金额、时间与报价版本。
 * @param paymentTxnNo 商城内部支付流水号。
 * @param originalReceipt 退款后原支付与唯一核销仍可追溯，用于核对退款后的可开票净额，禁止再次核销。
 */
public record LedgerTransaction(
        String orderNo,
        String transactionNo,
        String channel,
        BigDecimal amount,
        Integer pricingVersion,
        LocalDateTime paidAt,
        LocalDateTime checkedAt,
        boolean verified,
        String paymentTxnNo, boolean originalReceipt) {}
