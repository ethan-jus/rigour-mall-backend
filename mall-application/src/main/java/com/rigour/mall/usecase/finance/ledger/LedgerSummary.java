package com.rigour.mall.usecase.finance.ledger;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

/**
 * 金额、逾期、待开进项票按全部筛选条件汇总，分状态笔数只忽略收付款状态。两者都不受分页影响。
 *
 * @param totalAmount 当前筛选账款净总额。
 * @param paidAmount 累计已收或已付总额。
 * @param unpaidAmount 当前筛选内，订单账款仅汇总账期订单的未收余额，供应商账款汇总未付余额，均排除已关闭账款。
 * @param overdueCount 逾期账期订单数。
 * @param pendingInvoiceCount 当前筛选内明确待开且无有效进项票的账款数，按应付编号去重。
 * @param openCount 待收或待付笔数。
 * @param partialCount 部分结清笔数。
 * @param paidCount 已结清笔数。
 * @param closedCount 已关闭笔数。
 */
public record LedgerSummary(
        @Schema(description = "当前筛选账款净总额。") BigDecimal totalAmount,
        @Schema(description = "累计已收或已付总额。") BigDecimal paidAmount,
        @Schema(description = "当前筛选内，订单账款仅汇总账期订单的未收余额，供应商账款汇总未付余额，均排除已关闭账款。") BigDecimal unpaidAmount,
        @Schema(description = "逾期账期订单数。") long overdueCount,
        @Schema(description = "当前筛选内明确待开且无有效进项票的账款数，按应付编号去重。") long pendingInvoiceCount,
        @Schema(description = "待收或待付笔数。") long openCount,
        @Schema(description = "部分结清笔数。") long partialCount,
        @Schema(description = "已结清笔数。") long paidCount,
        @Schema(description = "已关闭笔数。") long closedCount) {}
