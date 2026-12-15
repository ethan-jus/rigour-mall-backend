package com.rigour.mall.catalog.internal.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 现有现金折扣周期表的运营维护字段。
 *
 * @param id 规则内部主键。
 * @param ruleCode 稳定业务编码。
 * @param name 规则名称。
 * @param cityCodesJson 市级区划编码的JSON，空列表表示省内全域。
 * @param provinceCodesJson 收货省码列表的 JSON，空列表为全国。
 * @param minOrderAmount 折前金额门槛，人民币元。
 * @param discountRate 自动现金折扣十进制倍率。
 * @param salesMinRateBps 手动折扣最低倍率基点。
 * @param salesMaxRateBps 手动折扣最高倍率基点。
 * @param validFrom 生效开始时间，UTC。
 * @param validTo 生效截止时间，UTC。
 * @param enabled 运营启用标记。
 * @param version 乐观锁版本。
 * @param createdBy 建立规则的员工ID。
 * @param updatedBy 最后维护的员工ID。
 */
@TableName("catalog_cash_discount_rule")
public record CashOrderRuleRow(@TableId(type = IdType.INPUT) Long id, String ruleCode, String name,
                              String provinceCodesJson, String cityCodesJson, BigDecimal minOrderAmount, BigDecimal discountRate,
                              Integer salesMinRateBps, Integer salesMaxRateBps, LocalDateTime validFrom,
                              LocalDateTime validTo, boolean enabled, long version, Long createdBy, Long updatedBy) {}
