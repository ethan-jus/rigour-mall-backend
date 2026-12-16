package com.rigour.mall.finance.api.ledger;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 凭证及附件联合查询的一行。一份凭证允许没有图片或对应多张图片。
 *
 * @param voucherNo 系统生成的收款单号或付款单号。
 * @param transactionNo 提交核销的真实流水号。
 * @param amount 本次收款核销或供应商付款金额。
 * @param confirmedAt 本次确认时间，UTC。
 * @param operatorId 财务经办员工主键。
 * @param fileRef 私桶凭证引用 JSON，无附件时为空。
 * @param supplementedAt 结清后补传时间，普通凭证为空。
 * @param supplementedBy 补传人员工主键。
 */
public record LedgerHistoryLine(
        String voucherNo,
        String transactionNo,
        BigDecimal amount,
        LocalDateTime confirmedAt,
        Long operatorId,
        String fileRef,
        LocalDateTime supplementedAt,
        Long supplementedBy) {}
