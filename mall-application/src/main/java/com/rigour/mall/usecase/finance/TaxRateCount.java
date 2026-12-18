package com.rigour.mall.usecase.finance;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 税率分布。
 *
 * @param taxRate 统计税率，未登记时按 0% 合并。
 * @param count 该税率票数。
 */
public record TaxRateCount(
        @Schema(description = "统计税率，未登记时按 0% 合并。") String taxRate,
        @Schema(description = "该税率票数。") long count) {
    /** 只用于财务汇总和展示，不回写申请或进项票原值。 */
    public static String display(String rate) {
        return rate == null || rate.isBlank() || "—".equals(rate.strip()) ? "0%" : rate;
    }
}
