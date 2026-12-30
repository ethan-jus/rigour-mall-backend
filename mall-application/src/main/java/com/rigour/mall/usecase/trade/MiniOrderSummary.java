package com.rigour.mall.usecase.trade;

import com.rigour.mall.finance.api.InvoiceStatus;
import com.rigour.mall.trade.api.OrderFulfillmentStatus;
import com.rigour.mall.trade.api.OrderPaymentStatus;
import com.rigour.mall.trade.api.OrderSettlementMode;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * 订单摘要，只提供可展示的状态和金额。
 * @param orderNo 销售订单编号。
 * @param version 取消或催发货时提交的订单版本。
 * @param clubCode 采购俱乐部编码，个人单为空。
 * @param mine 是否本人提交。门店负责人仅能操作自己的订单。
 * @param createdAt 下单时间。
 * @param settlementMode 结算方式。
 * @param paymentStatus 实际支付状态，账期签约不表示结清。
 * @param orderStatus 履约状态，未放行、已取消时为空。
 * @param invoiceStatus 开票状态。
 * @param payableAmount 应付总额，元。
 * @param dueDate 账期应收到期日，现金订单为空。
 * @param paymentDeadlineAt 现金支付截止时间。
 * @param productName 首件商品成交名称。
 * @param quantity 购买总件数，不含赠品。
 * @param lineCount 购买行数。
 * @param termCode 成交时的账期档位编码，现金单或未留存档位时为空。
 * @param creditDays 成交时的账期天数，现金单或未留存天数时为空。
 * @param creditReleased 账期单是否已放行，现金单为空。放行不能代替合同签署凭证。
 * @param receivedAmount 账期应收的实际核销金额，元，不含退货冲减。缺少有效账款时为空。
 * @param adjustedAmount 账期应收的累计调减金额，元，非实收。缺少有效账款时为空。
 * @param previewItems 实购商品的前三行成交快照，按明细顺序，排除赠品。
 * @param outstandingAmount 已放行账期的实际未收金额（元），非账期、未放行或应收异常时为空。
 * @param remindDays 当前配置的提前天数及逾期提醒间隔，0 关闭提醒，不适用时为空。
 * @param remindDate 北京时间提醒开始日期，不早于下单日，无需提醒时为空。
 * @param reminderDue 今天是否处于提醒窗口（含到期日），不代表发送过短信。
 * @param pricingVersion 当前成交报价版本，历史单缺失时为空。
 * @param discountSource 成交折扣来源，NONE 无折扣、CASH_DEFAULT 自动现金优惠、SALES_OVERRIDE 销售调价。
 * @param settledAt 账期足额结清的最后有效核销时间，未结清或无有效核销凭据时为空。
 */
public record MiniOrderSummary(String orderNo, long version, String clubCode, boolean mine, Instant createdAt,
        OrderSettlementMode settlementMode, OrderPaymentStatus paymentStatus, OrderFulfillmentStatus orderStatus,
        InvoiceStatus invoiceStatus, BigDecimal payableAmount, LocalDate dueDate, Instant paymentDeadlineAt,
        @Schema(description = "首个实购商品的成交名称") String productName,
        @Schema(description = "全部实购行的基础件数之和，不含赠品") long quantity,
        @Schema(description = "实购明细行数，不含赠品") long lineCount,
        String termCode, Integer creditDays,
        Boolean creditReleased, BigDecimal outstandingAmount, Instant settledAt, Integer remindDays,
        LocalDate remindDate,
        @Schema(description = "提醒已开启且临期至到期当天为 true，0 天始终为 false。逾期看 creditReminderStatus=OVERDUE，此字段不表示通知送达。")
        boolean reminderDue, Integer pricingVersion, String discountSource,
        @Schema(description = "账期有效应收的实际已核销金额，元，不含退货冲减。其他情况为空。") BigDecimal receivedAmount,
        @Schema(description = "账期有效应收的累计冲减额，元，不计为实收。其他情况为空。") BigDecimal adjustedAmount,
        @Schema(description = "最多前三条实购行的成交快照，不含赠品。完整商品以订单详情为准。") List<PreviewItem> previewItems,
        @Schema(description = "订单是否已取消或已关闭。支付已取消、账期全额冲减均不能单独作为判断依据。")
        boolean closed,
        @Schema(description = "订单取消或关闭时间，UTC。未关闭或历史缺失时为空。")
        Instant closedAt,
        @Schema(description = "标准关闭原因，不包含操作者输入的备注。未关闭时为空。")
        String closeReason,
        @Schema(description = "订单实际记录的支付时间，UTC。未记录时为空，不表示账期已核销。")
        Instant paidAt,
        @Schema(description = "订单履约完成时间，UTC。未完成或历史缺失时为空。")
        Instant completedAt,
        @Schema(description = "账期状态。0 天仍显示今日到期及逾期，已结清、异常或不适用时为空")
        CreditReminderStatus creditReminderStatus,
        @Schema(description = "距到期的北京时间自然日差。临期为正，今天为零，逾期为负，无对应状态时为空")
        Integer creditDueInDays,
        @Schema(description = "当前用户能否发起开票申请。仅 true 展示申请开票，提交时仍须复核。")
        boolean canApplyInvoice) {
    public enum CreditReminderStatus {
        DUE_SOON, DUE_TODAY, OVERDUE;

        static CreditReminderStatus on(LocalDate today, LocalDate start, LocalDate due) {
            if (start == null || due == null || today.isBefore(start)) return null;
            if (today.isAfter(due)) return OVERDUE;
            return today.equals(due) ? DUE_TODAY : DUE_SOON;
        }
    }

    /** 商品成交行。基础件数与所购销售单位数量分列，历史单未留存的规格及单位保持空值。 */
    public record PreviewItem(
            @Schema(description = "规格编码") String skuCode,
            @Schema(description = "成交商品名") String productName,
            @Schema(description = "成交规格说明") String skuSpec,
            @Schema(description = "商品首图") String imageUrl,
            @Schema(description = "基础单位件数") int quantity,
            @Schema(description = "基础单位") String baseUnit,
            @Schema(description = "按销售单位计量的购买数量") Integer saleQuantity,
            @Schema(description = "成交销售单位") String saleUnit) {}
}
