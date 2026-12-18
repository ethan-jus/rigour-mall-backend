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
        @Schema(description = "编辑时必填的当前并发版本。") @Positive(message = "规则版本号无效，请刷新后重试") Long version,
        @Schema(description = "新增时不传或留空，服务端生成 CD 加规则主键。编辑时不可修改已保存的编号。")
        @Size(max = 64, message = "规则编码不能超过 64 个字符") String ruleCode,
        @Schema(description = "现金折扣规则名称。")
        @NotBlank(message = "请填写折扣规则名称") @Size(max = 120, message = "规则名称不能超过 120 个字符") String ruleName,
        @Schema(description = "适用收货省份，空表示全国。")
        @Size(max = 34, message = "生效地区最多选择 34 个省份") List<String> provinceCodes,
        @Schema(description = "适用收货城市，空表示已选省内全部城市。")
        @Size(max = 400, message = "生效地区最多选择 400 个城市") List<String> cityCodes,
        @Schema(description = "折前金额门槛，人民币元。新设销售授权时必须大于零。")
        @NotNull(message = "请填写最低消费金额") @DecimalMin(value = "0", message = "最低消费金额不能为负数")
        @Digits(integer = 16, fraction = 2, message = "最低消费金额最多 16 位整数和 2 位小数")
        BigDecimal minOrderAmount,
        @Schema(description = "自动现金折扣成交倍率基点，范围 1 至 10000。无自动折扣时传 10000。",
                requiredMode = Schema.RequiredMode.REQUIRED, example = "10000")
        @Min(value = 1, message = "自动现金折扣至少为 1 个基点")
        @Max(value = 10000, message = "自动现金折扣不能超过 10000 个基点") int discountRateBps,
        @Schema(description = "最低销售折扣基点（1 至 10 折，步长 0.1 折），上下限均为空时仅参与自动折扣。",
                minimum = "1000", maximum = "10000", multipleOf = 100, example = "9100") Integer salesMinRateBps,
        @Schema(description = "最高销售折扣基点。销售可选档位为授权区间与 9.5 至 9.9 折档位的交集。",
                minimum = "1000", maximum = "10000", multipleOf = 100, example = "9900") Integer salesMaxRateBps,
        @Schema(description = "生效开始时点，UTC。") @NotNull(message = "请选择生效时间") Instant validFrom,
        @Schema(description = "失效时点，UTC。新设销售授权必填，可保留历史长期规则。") Instant validTo,
        @Schema(description = "兼容旧客户端，传入值忽略。新建默认停用，编辑保留原状态，启停请调用状态接口。",
                deprecated = true) Boolean enabled) {
    CashRuleDraft draft() {
        return new CashRuleDraft(ruleCode, ruleName, provinceCodes, cityCodes, minOrderAmount, discountRateBps,
                salesMinRateBps, salesMaxRateBps, validFrom, validTo, enabled);
    }
}
