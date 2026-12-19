package com.rigour.mall.catalog.internal;

import com.rigour.mall.catalog.api.promotion.PromotionRuleType;
import com.rigour.mall.foundation.PrefixedId;

/** 仅为新增记录编号。编辑、上下架、重放和商品图集始终沿用已保存的原号。 */
public final class CatalogBusinessCode {
    static final PrefixedId LISTING = new PrefixedId("ZS");
    static final PrefixedId PROMOTION = new PrefixedId("MZ");
    static final PrefixedId CASH_RULE = new PrefixedId("CD");

    /** 默认满额赠按渠道唯一，保留现有固定配置标识。 */
    static final String DEFAULT_PROMOTION = "PR-DEFAULT-MINI_PROGRAM";

    private CatalogBusinessCode() {}

    /** 单条新增、批量导入均在入库前核对货架号和本行主键。 */
    public static void requireNewListing(long id, String number) {
        if (!LISTING.matches(number, id)) {
            throw new IllegalArgumentException("新增在售商品编号须为 ZS 加本货架主键");
        }
    }

    /** 普通买赠绑定规则主键，不能冒用默认赠品配置标识。 */
    public static void requireNewPromotion(long id, PromotionRuleType type, String number) {
        if (type == PromotionRuleType.DEFAULT_GIFT && DEFAULT_PROMOTION.equals(number)) {
            return;
        }
        if (type != PromotionRuleType.PRODUCT_GIFT || !PROMOTION.matches(number, id)) {
            throw new IllegalArgumentException("新增买赠规则编号与规则类型或主键不符");
        }
    }
}
