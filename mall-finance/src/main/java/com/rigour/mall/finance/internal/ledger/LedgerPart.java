package com.rigour.mall.finance.internal.ledger;

import com.rigour.mall.finance.api.ledger.LedgerStatus;
import java.math.BigDecimal;

/**
 * 历史分批到期明细，仅整单全额收款时一并结清。
 *
 * @param receivableNo 所属应收单号。
 * @param partAmount 该批应收金额。
 * @param paidAmount 已核销金额。
 * @param status 本批结算状态。
 */
public record LedgerPart(
        String receivableNo,
        BigDecimal partAmount,
        BigDecimal paidAmount,
        LedgerStatus status) {}
