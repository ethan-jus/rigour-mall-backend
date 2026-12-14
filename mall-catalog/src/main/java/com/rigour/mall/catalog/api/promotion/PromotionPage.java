package com.rigour.mall.catalog.api.promotion;

import java.util.List;

/**
 * 小程序渠道的普通规则分页和默认满额赠配置摘要。
 *
 * @param defaultPromotion 渠道唯一默认配置，首次配置前为空。
 * @param items 当前页的普通买赠规则。
 * @param total 符合条件的普通规则总数。
 * @param activeCount 渠道内所有处于已生效状态的普通规则数量。
 * @param page 从一开始的当前页码。
 * @param size 每页容量。
 */
public record PromotionPage(
        PromotionRule defaultPromotion,
        List<PromotionRule> items,
        long total,
        long activeCount,
        int page,
        int size) {}
