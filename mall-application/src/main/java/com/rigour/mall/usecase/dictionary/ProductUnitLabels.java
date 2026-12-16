package com.rigour.mall.usecase.dictionary;

import java.util.Map;

/**
 * 商品主档与交易共用的计量单位展示名。计算、提交复核仍用基础数量和箱规。
 * @param primary 主计量单位编码与名称，含历史单位
 * @param auxiliary 辅助计量单位编码与名称，含历史单位
 */
public record ProductUnitLabels(Map<String, String> primary, Map<String, String> auxiliary) {
    /** 只按编码计算，无须为成交复核查询展示名称。 */
    public static final ProductUnitLabels CODES = new ProductUnitLabels(Map.of(), Map.of());

    /** 无字典记录的旧单位沿用原始值。 */
    public String base(String code) {
        return code == null ? null : primary.getOrDefault(code, code);
    }

    /** 箱规的固定业务编码为“箱”，与主单位同名时仍取辅助单位。 */
    public String box() {
        return auxiliary.getOrDefault("箱", "箱");
    }
}
