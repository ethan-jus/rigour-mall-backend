package com.rigour.mall.trade.api;

import com.rigour.mall.foundation.BizException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 下单用例在事务内复核后确认的订单数据。
 *
 * @param buyerId 已锁定的下单用户 ID。
 * @param userNo 从已锁定的会员主档取得的下单用户编号。
 * @param clubId 下单俱乐部 ID，个人订单为空。
 * @param clubCode 已复核采购权限的俱乐部编号，个人订单为空。
 * @param settlementMode 首次建单时锁定的结算方式。
 * @param requestKey 按买家隔离的请求键 SHA-256 十六进制摘要。
 * @param requestHash 规范化下单内容的 SHA-256 十六进制摘要。
 * @param quoteTokenHash 预结算令牌的 SHA-256 十六进制摘要。
 * @param termCode 生效账期档位的业务编码，现金单为空。
 * @param creditTermDays 冻结的账期天数，现金单为空。
 * @param buyerNote 买家提交的下单备注。
 * @param goodsAmount 折扣前商品合计，人民币元。
 * @param discountAmount 订单总优惠金额，人民币元。
 * @param freightAmount 下单时确认的运费，人民币元。
 * @param payableAmount 建单应付总计，人民币元。
 * @param createdAt 首次下单时间，UTC。
 * @param paymentDeadlineAt 现金单付款截止时间，UTC，账期单为空。
 * @param policyVersionId 本单采用的交易策略版本，使用基线缺省时为空。
 * @param policyVersion 本次生效的交易策略业务版本号，使用基线缺省时为空。
 * @param address 本次成交冻结的收货地址快照。
 * @param items 本次成交冻结的实购商品。
 * @param gifts 本次成交冻结的赠品，无赠品使用空列表。
 * @param salesOwnerId 归属员工 ID，缺少可核验归属时为空。
 * @param discountRate 首次报价所用成交折扣率，取值 0–1，无适用折扣率时为空。
 * @param reservedOrderId 账期预览分配的订单编号数字部分，来源仅限已核验报价。现金为空。
 * @param buyerPhone 本次下单时已核验的商城买家手机号。
 */
public record OrderSubmissionDraft(long buyerId, String userNo, Long clubId, String clubCode,
                                   OrderSettlementMode settlementMode, String requestKey,
                                   String requestHash, String quoteTokenHash, String termCode, Integer creditTermDays,
                                   String buyerNote, BigDecimal goodsAmount, BigDecimal discountAmount,
                                   BigDecimal freightAmount, BigDecimal payableAmount, LocalDateTime createdAt,
                                   LocalDateTime paymentDeadlineAt, Long policyVersionId, String policyVersion,
                                   OrderSubmissionAddress address,
                                   List<OrderSubmissionItem> items, List<OrderSubmissionGift> gifts, Long salesOwnerId,
                                   BigDecimal discountRate, String buyerPhone, Long reservedOrderId) {
    /** 仅新建订单复核成交分摊。历史查询、改价和退款均读取各自冻结的成交版本。 */
    public void requireConsistentAmounts() {
        BigDecimal rate = discountRate == null ? BigDecimal.ONE : discountRate;
        if (items == null || items.isEmpty() || settlementMode == null
                || !money(goodsAmount) || !money(discountAmount) || !money(freightAmount)
                || !money(payableAmount) || payableAmount.signum() <= 0
                || rate.signum() <= 0 || rate.compareTo(BigDecimal.ONE) > 0
                || settlementMode == OrderSettlementMode.CREDIT && rate.compareTo(BigDecimal.ONE) != 0) {
            throw inconsistent();
        }
        BigDecimal gross = BigDecimal.ZERO;
        BigDecimal net = BigDecimal.ZERO;
        for (var line : items) {
            if (line == null || line.saleQuantity() <= 0 || line.packQuantity() <= 0
                    || (long) line.saleQuantity() * line.packQuantity() != line.quantity()
                    || !money(line.unitPrice()) || line.unitPrice().signum() <= 0
                    || !money(line.lineDiscountAmount()) || !money(line.linePayableAmount())) {
                throw inconsistent();
            }
            var amount = line.unitPrice().multiply(BigDecimal.valueOf(line.saleQuantity()));
            gross = gross.add(amount);
            net = net.add(line.linePayableAmount());
            if (amount.compareTo(line.linePayableAmount().add(line.lineDiscountAmount())) != 0
                    || gross.multiply(rate).setScale(2, RoundingMode.HALF_UP).compareTo(net) != 0) {
                throw inconsistent();
            }
        }
        if (gross.compareTo(goodsAmount) != 0 || net.compareTo(goodsAmount.subtract(discountAmount)) != 0
                || payableAmount.compareTo(net.add(freightAmount)) != 0) {
            throw inconsistent();
        }
    }

    private static boolean money(BigDecimal value) {
        return value != null && value.signum() >= 0 && value.stripTrailingZeros().scale() <= 2;
    }

    private static BizException inconsistent() {
        return BizException.stateConflict("商品数量、折扣分摊或订单应付金额不一致，请重新预结算");
    }
}
