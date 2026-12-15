package com.rigour.mall.web.admin.trade;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/** 现金折扣规则可选省份及其城市。 */
public record CashRuleRegion(
        @Schema(description = "六位省级区划编码。") String code,
        @Schema(description = "省级地区名称。") String name,
        @Schema(description = "该省份的可选城市。") List<CashRuleCity> children) {}
