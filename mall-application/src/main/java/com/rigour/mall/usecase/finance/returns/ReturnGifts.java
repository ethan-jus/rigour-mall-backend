package com.rigour.mall.usecase.finance.returns;

import static com.rigour.mall.usecase.finance.returns.ReturnSettlement.require;

import com.rigour.mall.catalog.api.checkout.CheckoutGiftRule;
import com.rigour.mall.catalog.api.checkout.CheckoutPromotionItem;
import com.rigour.mall.catalog.api.enums.SaleUnitMode;
import com.rigour.mall.catalog.api.promotion.PromotionRuleType;
import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.usecase.dictionary.ProductUnitLabels;
import com.rigour.mall.usecase.trade.checkout.CheckoutCalculator;

/** 逐原赠品规格核对实物，不选新活动，不调整退款金额。 */
public final class ReturnGifts {
    private ReturnGifts() {}

    /** 数量均按基础件累计。signed 只含有效实签，排除未发、在途和拒收。 */
    public record Gift(String orderNo, String ruleNo, long ruleVersion, String skuCode,
                       int original, int signed, int recovered, int waived) {}

    /** stillDue 是退货后仍应赠件数，toRecover 是还需追回的件数。 */
    public record Estimate(String skuCode, int stillDue, int toRecover) {}

    /** 只接收下单时选中的活动版本与赠品记录，无法复原原资格时抛出业务冲突。 */
    public static Estimate estimate(ReturnSettlement.Estimate settlement, Gift gift, CheckoutGiftRule rule) {
        require(settlement != null && gift != null && rule != null && rule.ruleNo() != null
                && !rule.ruleNo().isBlank() && rule.ruleNo().equals(gift.ruleNo())
                && rule.version() > 0 && rule.version() == gift.ruleVersion()
                && settlement.orderNo().equals(gift.orderNo()), FinanceError.GIFT_PROMOTION_MISMATCH);
        require(rule.ruleType() == PromotionRuleType.DEFAULT_GIFT && rule.condition() == null
                || rule.ruleType() == PromotionRuleType.PRODUCT_GIFT && rule.condition() != null,
                FinanceError.GIFT_THRESHOLD_INVALID);
        // 冻结门槛与活动一致，允许四位小数。按原值比较，不能按实收金额的分精度截断或拒绝。
        var threshold = rule.minOrderAmount();
        require(threshold != null && threshold.signum() >= 0 && threshold.scale() <= 4
                && threshold.precision() - (long) threshold.scale() <= 17
                && (rule.ruleType() != PromotionRuleType.DEFAULT_GIFT || threshold.signum() > 0),
                FinanceError.GIFT_THRESHOLD_INVALID);
        if (rule.condition() != null) {
            validate(rule.condition());
        }
        validate(rule.gift());
        require(rule.gift().skuCode().equals(gift.skuCode())
                && (long) rule.gift().quantity() * rule.gift().packQty() == gift.original()
                && gift.signed() >= 0 && gift.signed() <= gift.original()
                && gift.recovered() >= 0 && gift.waived() >= 0
                && (long) gift.recovered() + gift.waived() <= gift.signed(), FinanceError.GIFT_HISTORY_MISMATCH);
        require(eligible(rule, settlement.original()), FinanceError.GIFT_CONDITION_UNMET);
        int stillDue = eligible(rule, settlement.remaining()) ? gift.original() : 0;
        int toRecover = Math.max(0, gift.signed() - gift.recovered() - gift.waived() - stillDue);
        return new Estimate(gift.skuCode(), stillDue, toRecover);
    }

    private static boolean eligible(CheckoutGiftRule rule, ReturnSettlement.Goods goods) {
        // 与预结算共用原门槛的整箱换算和折前金额判定。无需查询当前主档和计量字典。
        return CheckoutCalculator.option(rule, goods.gross(), goods.quantities(), rule, ProductUnitLabels.CODES)
                .eligible();
    }

    private static void validate(CheckoutPromotionItem item) {
        require(item != null && item.skuCode() != null && !item.skuCode().isBlank()
                && item.quantity() > 0 && item.unitMode() != null && item.packQty() > 0
                && (item.unitMode() != SaleUnitMode.SINGLE || item.packQty() == 1),
                FinanceError.GIFT_PACK_MISSING);
    }
}
