package com.rigour.mall.usecase.finance.ledger;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * 财务确认及补传历史。
 *
 * @param voucherNo 收款单号或付款单号。
 * @param transactionNo 真实交易或银行流水号。
 * @param amount 本次确认金额，补传不产生金额。
 * @param confirmedAt 确认时间或补传时间。
 * @param operatorName 财务经办人或系统自动核销标识。
 * @param supplement 是否为结清后补传凭证。
 * @param attachments 当前批次的私桶图片。
 */
public record LedgerEntry(
        String voucherNo,
        String transactionNo,
        BigDecimal amount,
        Instant confirmedAt,
        String operatorName,
        boolean supplement,
        List<LedgerAttachment> attachments) {}
