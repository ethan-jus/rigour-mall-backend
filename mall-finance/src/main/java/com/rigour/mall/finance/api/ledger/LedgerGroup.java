package com.rigour.mall.finance.api.ledger;

import java.math.BigDecimal;

/**
 * 仅按账款状态汇总，不加载当前页外的交易流水和单据详情。
 *
 * @param status 账款结算状态。
 * @param count 对应状态的笔数。
 * @param amount 账款净额。
 * @param paid 已收或已付金额。
 * @param pending 明确标记待开且未登记有效进项票的应付笔数。
 */
public record LedgerGroup(LedgerStatus status, long count, BigDecimal amount, BigDecimal paid, long pending) {}
