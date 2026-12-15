package com.rigour.mall.web.admin.trade;

import io.swagger.v3.oas.annotations.media.Schema;

/** 现金折扣规则可选城市。 */
public record CashRuleCity(
        @Schema(description = "六位市级区划编码。") String code,
        @Schema(description = "市级地区名称。") String name) {}
