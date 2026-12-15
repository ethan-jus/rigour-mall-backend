package com.rigour.mall.web.admin.trade;

import com.rigour.mall.catalog.api.cash.CashRuleDraft;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** 后台现金折扣周期规则创建与完整编辑。 */
public record CashOrderRuleRequest(
        @Schema(description = "编辑时必填的当前并发版本。") @Positive Long version,
        @Schema(description = "创建时可指定业务编号，留空则由服务生成。") @Size(max = 64) String ruleCode,
        @Schema(description = "现金折扣规则名称。") @NotBlank @Size(max = 120) String ruleName,
        @Schema(description = "适用收货省份，空表示全国。") @Size(max = 34) List<String> provinceCodes,
        @Schema(description = "适用收货城市，空表示已选省内全部城市。") @Size(max = 400) List<String> cityCodes,
        @Schema(description = "折前金额门槛，人民币元。") @NotNull @DecimalMin("0") @Digits(integer = 16, fraction = 2)
        BigDecimal minOrderAmount,
        @Schema(description = "自动现金折扣成交倍率基点，范围 1 至 10000。") @Min(1) @Max(10000) int discountRateBps,
        @Schema(description = "人工销售折扣最低基点。") Integer salesMinRateBps,
        @Schema(description = "人工销售折扣最高基点。") Integer salesMaxRateBps,
        @Schema(description = "生效开始时点，UTC。") @NotNull Instant validFrom,
        @Schema(description = "失效时点，UTC；为空时长期生效。") Instant validTo,
        @Schema(description = "规则启用标记，新建省略时为停用。") Boolean enabled) {
    CashRuleDraft draft() {
        return new CashRuleDraft(ruleCode, ruleName, provinceCodes, cityCodes, minOrderAmount, discountRateBps,
                salesMinRateBps, salesMaxRateBps, validFrom, validTo, enabled);
    }
}
