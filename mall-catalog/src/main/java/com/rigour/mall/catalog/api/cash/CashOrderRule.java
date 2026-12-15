package com.rigour.mall.catalog.api.cash;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * 现金支付自动折扣及授权销售手动折扣规则。
 *
 * @param id 稳定规则内部编号，以十进制字符串对外传输。
 * @param ruleCode 可审计的规则业务编码。
 * @param ruleName 规则名称。
 * @param cityCodes 适用收货市级区划编码，空表示所选省内全部城市。
 * @param provinceCodes 适用收货省份的行政区划编码，空为全国。
 * @param minOrderAmount 达到规则的折前最低金额，人民币元。
 * @param discountRateBps 自动成交倍率基点。
 * @param salesMinRateBps 手动销售折扣最低倍率，和最高倍率均为空时不授权。
 * @param salesMaxRateBps 手动销售折扣最高倍率。
 * @param validFrom 周期生效起点，UTC。
 * @param validTo 周期失效时点，UTC；为空时长期生效。
 * @param enabled 后台是否启用规则。
 * @param version 当前并发版本。
 */
public record CashOrderRule(String id, String ruleCode, String ruleName, List<String> provinceCodes, List<String> cityCodes,
                             BigDecimal minOrderAmount, int discountRateBps, Integer salesMinRateBps,
                             Integer salesMaxRateBps, Instant validFrom, Instant validTo, boolean enabled, long version) {}
