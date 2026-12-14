package com.rigour.mall.catalog.api.promotion;

/**
 * 促销保存后的编号与版本。
 *
 * @param ruleNo 规则业务编号。
 * @param version 下一次编辑使用的规则版本。
 */
public record PromotionSaved(
        String ruleNo,
        long version) {}
