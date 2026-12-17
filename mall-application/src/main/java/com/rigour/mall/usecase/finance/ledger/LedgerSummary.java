package com.rigour.mall.usecase.finance.ledger;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

/**
 * 当前业务筛选下的金额与分状态统计，不受状态页签和分页影响。
 *
 * @param totalAmount 当前筛选账款净总额。
 * @param paidAmount 累计已收或已付总额。
 * @param unpaidAmount 待结清余额，已关闭不再计入。
 * @param overdueCount 逾期账期订单数。
 * @param pendingInvoiceCount 未登记有效进项票的应付单数，含已关闭账款，不限付款和进项票状态。
 * @param openCount 待收或待付笔数。
 * @param partialCount 部分结清笔数。
 * @param paidCount 已结清笔数。
 * @param closedCount 已关闭笔数。
 */
public record LedgerSummary(
        @Schema(description = "当前筛选账款净总额。") BigDecimal totalAmount,
        @Schema(description = "累计已收或已付总额。") BigDecimal paidAmount,
        @Schema(description = "待结清余额，已关闭不再计入。") BigDecimal unpaidAmount,
        @Schema(description = "逾期账期订单数。") long overdueCount,
        @Schema(description = "未登记有效进项票的应付单数，含已关闭账款，不限付款和进项票状态。") long pendingInvoiceCount,
        @Schema(description = "待收或待付笔数。") long openCount,
        @Schema(description = "部分结清笔数。") long partialCount,
        @Schema(description = "已结清笔数。") long paidCount,
        @Schema(description = "已关闭笔数。") long closedCount) {}
