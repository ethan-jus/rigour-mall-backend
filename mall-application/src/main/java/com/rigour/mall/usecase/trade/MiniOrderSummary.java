package com.rigour.mall.usecase.trade;

import com.rigour.mall.finance.api.InvoiceStatus;
import com.rigour.mall.trade.api.OrderFulfillmentStatus;
import com.rigour.mall.trade.api.OrderPaymentStatus;
import com.rigour.mall.trade.api.OrderSettlementMode;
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
 * @param remindDays 当前配置的提前提醒天数，0 表示到期当日，不适用时为空。
 * @param remindDate 北京时间提醒开始日期，不早于下单日，无需提醒时为空。
 * @param reminderDue 今天是否处于提醒窗口（含到期日），不代表发送过短信。
 * @param pricingVersion 当前成交报价版本，历史单缺失时为空。
 * @param discountSource 成交折扣来源，NONE 无折扣、CASH_DEFAULT 自动现金优惠、SALES_OVERRIDE 销售调价。
 * @param settledAt 账期足额结清的最后有效核销时间，未结清或无有效核销凭据时为空。
 */
public record MiniOrderSummary(String orderNo, long version, String clubCode, boolean mine, Instant createdAt,
        OrderSettlementMode settlementMode, OrderPaymentStatus paymentStatus, OrderFulfillmentStatus orderStatus,
        InvoiceStatus invoiceStatus, BigDecimal payableAmount, LocalDate dueDate, Instant paymentDeadlineAt,
        String productName, long quantity, long lineCount, String termCode, Integer creditDays,
        Boolean creditReleased, BigDecimal outstandingAmount, Instant settledAt, Integer remindDays,
        LocalDate remindDate, boolean reminderDue, Integer pricingVersion, String discountSource,
        BigDecimal receivedAmount, BigDecimal adjustedAmount, List<PreviewItem> previewItems) {
    /** 商品成交行。基础件数与所购销售单位数量分列，历史单未留存的规格及单位保持空值。 */
    public record PreviewItem(String skuCode, String productName, String skuSpec, String imageUrl,
                              int quantity, String baseUnit, Integer saleQuantity, String saleUnit) {}
}
