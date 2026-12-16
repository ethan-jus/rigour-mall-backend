package com.rigour.mall.credit.internal.model;

/**
 * 按规则、档次定位的分档明细。
 *
 * @param code 账期规则编码。
 * @param termCode 对应订单档位编码，仅查询填充，更新按规则编码和预警级别定位。
 * @param days 档位自然日数。
 * @param tierNo 从一开始的预警级别。
 * @param tierName 预警名称。
 * @param upperDays 当前区间上界，首档取规则天数。
 * @param color 展示颜色。
 */
public record AccountTierRow(
        String code,
        String termCode,
        int days,
        int tierNo,
        String tierName,
        int upperDays,
        String color) {}
