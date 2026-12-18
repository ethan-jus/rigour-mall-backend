package com.rigour.mall.catalog.internal;

import com.rigour.mall.catalog.api.promotion.PromotionRuleType;
import java.util.Locale;

/** 生成并校验新货架和买赠规则编号。历史别名仅用于查询和幂等重试。 */
public final class CatalogBusinessCode {
    private static final String LISTING_PREFIX = "SAL-";
    private static final String PROMOTION_PREFIX = "PR-";

    /** 小程序渠道唯一公开的默认满额赠配置编号。 */
    static final String DEFAULT_PROMOTION = "PR-DEFAULT-MINI_PROGRAM";

    private CatalogBusinessCode() {}

    /**
     * 从已分配的单调毫秒值生成稳定货架编号。
     *
     * @param number 数据库分配的 13 位毫秒编号。
     * @return SAL- 和后续 13 位数字组成的货架编号。
     */
    static String listing(long number) {
        validateListingNumber(number);
        return LISTING_PREFIX + number;
    }

    /**
     * 校验货架号码仍在 13 位整数范围内。
     *
     * @param number 已分配的货架号码。
     */
    static void validateListingNumber(long number) {
        if (!isListingNumber(number)) {
            throw new IllegalStateException("在售商品编号超出 13 位毫秒取值范围");
        }
    }

    private static boolean isListingNumber(long number) {
        return number >= 1_000_000_000_000L && number <= 9_999_999_999_999L;
    }

    /** 单条新增和导入共用的入库检查，毫秒号与货架主键独立分配。 */
    public static void requireNewListing(String saleProductNo) {
        long number = suffix(saleProductNo, LISTING_PREFIX);
        if (!isListingNumber(number) || !listing(number).equals(saleProductNo)) {
            throw new IllegalArgumentException("新增在售商品须使用 SAL- 加 13 位毫秒编号");
        }
    }

    /**
     * 用数据库事务内分配的全局买赠流水生成普通规则编号。
     *
     * @param sequence 递增且不会重新分配的规则流水，从 1 起。
     * @return PR- 开头的规则编号，流水最少显示三位。
     */
    static String promotion(long sequence) {
        if (sequence < 1) {
            throw new IllegalArgumentException("普通买赠规则流水须从 1 开始");
        }
        return String.format(Locale.ROOT, PROMOTION_PREFIX + "%03d", sequence);
    }

    /** 新增时校验编号与规则类型，默认满额赠不能占用普通买赠流水。 */
    public static void requireNewPromotion(PromotionRuleType type, String ruleNo) {
        if (type == PromotionRuleType.DEFAULT_GIFT && DEFAULT_PROMOTION.equals(ruleNo)) {
            return;
        }
        if (type == PromotionRuleType.PRODUCT_GIFT) {
            long sequence = suffix(ruleNo, PROMOTION_PREFIX);
            if (sequence > 0 && promotion(sequence).equals(ruleNo)) {
                return;
            }
        }
        throw new IllegalArgumentException("新增买赠规则的编号与规则类型不符");
    }

    // 无效后缀返回两类编号都不会分配的 0。再次按生成规则比对原文，排除非 ASCII 数字、额外补零和正号。
    private static long suffix(String code, String prefix) {
        if (code == null || !code.startsWith(prefix)) {
            return 0;
        }
        try {
            return Long.parseLong(code, prefix.length(), code.length(), 10);
        } catch (NumberFormatException invalid) {
            return 0;
        }
    }
}
