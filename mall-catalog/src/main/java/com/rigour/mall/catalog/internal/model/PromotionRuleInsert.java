package com.rigour.mall.catalog.internal.model;

import com.rigour.mall.catalog.api.promotion.PromotionRuleType;
import com.rigour.mall.catalog.internal.CatalogBusinessCode;
import java.math.BigDecimal;

/**
 * 小程序渠道买赠规则主表新增参数。查询、编辑和旧号重试沿用原记录。
 *
 * @param id 规则主键。
 * @param ruleNo 规则业务编号。
 * @param type 普通商品买赠或默认满额赠。
 * @param name 规则名称。
 * @param minimum 订单金额门槛，单位为元。
 * @param actorId 创建人员工主键。
 */
public record PromotionRuleInsert(long id, String ruleNo, PromotionRuleType type, String name,
                                  BigDecimal minimum, long actorId) {
    public PromotionRuleInsert {
        if (id <= 0) {
            throw new IllegalArgumentException("新增买赠规则须有正数主键");
        }
        CatalogBusinessCode.requireNewPromotion(id, type, ruleNo);
    }
}
