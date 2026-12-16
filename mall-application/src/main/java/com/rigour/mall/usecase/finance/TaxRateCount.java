package com.rigour.mall.usecase.finance;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 税率分布。
 *
 * @param taxRate 税率。
 * @param count 该税率票数。
 */
public record TaxRateCount(
        @Schema(description = "税率。") String taxRate,
        @Schema(description = "该税率票数。") long count) {}
