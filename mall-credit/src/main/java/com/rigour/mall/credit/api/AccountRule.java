package com.rigour.mall.credit.api;

import java.util.List;

/**
 * 品类账期规则。
 *
 * @param code 稳定规则编码，A 台呢和鹰眼，B 快消品及其他。
 * @param days 订单创建日起计算的自然日数，范围 3 至 365 天。
 * @param tiers 从正常到高风险排列的三档预警。
 */
public record AccountRule(
        String code,
        Integer days,
        List<WarningTier> tiers) {}
