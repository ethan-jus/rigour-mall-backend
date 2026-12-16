package com.rigour.mall.credit.internal;

import com.rigour.mall.credit.api.AccountRule;
import com.rigour.mall.credit.api.AccountRuleSettings;
import com.rigour.mall.credit.api.AccountSettings;
import com.rigour.mall.credit.api.WarningTier;
import com.rigour.mall.credit.internal.model.AccountTierRow;
import com.rigour.mall.foundation.BizException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 账期和预警作为一个配置单元修改，不追溯修改已签合同、历史授信及订单的到期日。 */
@Service
class DatabaseAccountRuleSettings implements AccountRuleSettings {
    /** 按品类分组的规则入口，与查询映射和公共字典保持一致。扩展时保留已签订单原编码。 */
    private static final List<String> CATEGORY_RULES = List.of("A", "B");
    /** 每个品类的预警档位数。 */
    private static final int TIER_COUNT = 3;
    private final AccountRuleMapper mapper;

    DatabaseAccountRuleSettings(AccountRuleMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    @Transactional(readOnly = true)
    public AccountSettings read() {
        var policy = mapper.policy();
        var rows = mapper.tiers();
        if (policy == null || rows.size() != CATEGORY_RULES.size() * TIER_COUNT) {
            throw BizException.stateConflict("账期预警主档或档位不完整");
        }
        var rules = new ArrayList<AccountRule>();
        for (String code : CATEGORY_RULES) {
            var tiers = rows.stream().filter(row -> code.equals(row.code())).toList();
            if (tiers.size() != TIER_COUNT) {
                throw BizException.stateConflict("每条规则须有三档预警");
            }
            var result = new ArrayList<WarningTier>();
            for (int i = 0; i < TIER_COUNT; i++) {
                var tier = tiers.get(i);
                int min = i == TIER_COUNT - 1 ? 0 : tiers.get(i + 1).upperDays();
                result.add(new WarningTier(tier.tierName(), min, tier.upperDays(), tier.color()));
            }
            rules.add(new AccountRule(code, tiers.getFirst().termCode(), tiers.getFirst().days(), result));
        }
        return new AccountSettings(policy.version(), policy.cashDiscount(), policy.accountLimit(), policy.remindDays(), rules);
    }

    @Override
    @Transactional
    public AccountSettings save(AccountSettings settings, long actorId) {
        var rows = validate(settings);
        // 整组先争用同一版本，校验影响行数以阻止部分规则落库。
        if (mapper.changePolicy(settings, actorId) != 1) {
            throw BizException.versionConflict("账期配置已更新，请刷新后重试");
        }
        if (mapper.changeTerms(settings, actorId) != CATEGORY_RULES.size()
                || mapper.changeTiers(rows, actorId) != rows.size()) {
            throw BizException.stateConflict("账期规则缺失，本次保存已回滚");
        }
        return read();
    }

    private static List<AccountTierRow> validate(AccountSettings value) {
        if (value == null || value.version() == null || value.version() < 1
                || value.cashDiscount() == null || value.cashDiscount().signum() <= 0
                || value.cashDiscount().compareTo(BigDecimal.TEN) > 0 || value.cashDiscount().stripTrailingZeros().scale() > 1
                || value.accountLimit() == null || value.accountLimit().signum() <= 0
                || value.accountLimit().compareTo(BigDecimal.TEN.pow(16)) >= 0 || value.accountLimit().stripTrailingZeros().scale() > 2
                || value.remindDays() == null || !Set.of(0, 3, 7).contains(value.remindDays())
                || value.rules() == null || value.rules().size() != CATEGORY_RULES.size()) {
            throw BizException.badRequest("请检查版本、现金折数、额度、提醒天数及两条账期规则");
        }
        var codes = new HashSet<String>();
        var rows = new ArrayList<AccountTierRow>();
        for (var rule : value.rules()) {
            if (rule == null || rule.code() == null || !CATEGORY_RULES.contains(rule.code()) || !codes.add(rule.code())
                    || rule.days() == null || rule.days() < 3 || rule.days() > 365
                    || rule.tiers() == null || rule.tiers().size() != TIER_COUNT) {
                throw BizException.badRequest("A、B 各需三档完整预警，账期须为 3 至 365 个自然日");
            }
            var colors = new HashSet<String>();
            int bound = rule.days();
            for (int i = 0; i < TIER_COUNT; i++) {
                var tier = rule.tiers().get(i);
                if (tier == null || tier.name() == null || tier.name().isBlank() || tier.name().length() > 40) {
                    throw BizException.badRequest("预警档位名称必填，最多 40 个字符");
                }
                if (tier.max() == null || tier.max() != bound || tier.min() == null
                        || tier.min() < 0 || tier.min() >= bound || tier.color() == null
                        || !tier.color().matches("#[0-9a-fA-F]{6}") || !colors.add(tier.color().toUpperCase(Locale.ROOT))) {
                    throw BizException.badRequest("预警需连续覆盖账期，三档颜色必须有效且不同");
                }
                rows.add(new AccountTierRow(rule.code(), null, rule.days(), i + 1, tier.name().strip(), bound, tier.color()));
                bound = tier.min();
            }
            if (bound != 0) {
                throw BizException.badRequest("末档下界必须为零");
            }
        }
        return rows;
    }
}
