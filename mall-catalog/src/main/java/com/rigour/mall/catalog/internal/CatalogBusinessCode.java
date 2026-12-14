package com.rigour.mall.catalog.internal;

import java.util.Locale;

/** 生成在售商品编号和普通商品买赠规则编号。 */
final class CatalogBusinessCode {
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
        return "SAL-" + number;
    }

    /**
     * 校验货架号码仍在 13 位整数范围内。
     *
     * @param number 已分配的货架号码。
     */
    static void validateListingNumber(long number) {
        if (number < 1_000_000_000_000L || number > 9_999_999_999_999L) {
            throw new IllegalStateException("在售商品编号超出 13 位毫秒取值范围");
        }
    }

    /**
     * 用数据库事务内分配的全局买赠流水生成普通规则编号。
     *
     * @param sequence 递增且不会重新分配的规则流水，从 1 起。
     * @return PR- 开头的规则编号，流水最少显示三位。
     */
    static String promotion(long sequence) {
        return String.format(Locale.ROOT, "PR-%03d", sequence);
    }
}
