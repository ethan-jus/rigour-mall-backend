package com.rigour.mall.credit.api;

import java.math.BigDecimal;
import java.util.List;

/**
 * 账期规则配置，变更对后续订单生效。
 *
 * @param version 整组配置的乐观锁版本。
 * @param cashDiscount 现金参考折数，8 表示八折，成交匹配实时有效规则。
 * @param accountLimit 新俱乐部默认授信额度，人民币元，不追溯调整已有额度。
 * @param remindDays 到期前提醒天数，零表示不提醒。
 * @param rules 按业务规则编码组织的分档明细。
 */
public record AccountSettings(
        Integer version,
        BigDecimal cashDiscount,
        BigDecimal accountLimit,
        Integer remindDays,
        List<AccountRule> rules) {}
