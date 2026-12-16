package com.rigour.mall.catalog.api.cash;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * 后台现金折扣规则的编辑内容。
 *
 * @param ruleCode 新建时可指定的业务编码，编辑时沿用已保存值。
 * @param ruleName 规则名称。
 * @param cityCodes 适用收货市级区划编码，空表示所选省内全部城市。
 * @param provinceCodes 适用收货省份的区划编码，空表示全国。
 * @param minOrderAmount 折前金额门槛，人民币元。
 * @param discountRateBps 小程序自动现金折扣倍率基点。
 * @param salesMinRateBps 手动销售折扣最低倍率基点，1 至 10 折，步长 0.1 折。
 * @param salesMaxRateBps 手动销售折扣最高倍率基点，和最低倍率均为空时仅参与自动折扣。
 * @param validFrom 生效时间，UTC。
 * @param validTo 失效时间，UTC。
 * @param enabled 兼容旧客户端的启用标记，不用于写入。新建默认停用，编辑保留原启用状态。
 */
public record CashRuleDraft(String ruleCode, String ruleName, List<String> provinceCodes, List<String> cityCodes, BigDecimal minOrderAmount,
                            int discountRateBps, Integer salesMinRateBps, Integer salesMaxRateBps, Instant validFrom,
                            Instant validTo, Boolean enabled) {}
