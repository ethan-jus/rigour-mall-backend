package com.rigour.mall.credit.internal;

import com.rigour.mall.credit.api.AccountSettings;
import com.rigour.mall.credit.api.AccountSettings.Mode;
import com.rigour.mall.credit.api.CreditError;
import com.rigour.mall.credit.api.PaymentTerms;
import com.rigour.mall.credit.internal.model.AccountPolicyRow;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 支付配置按主策略版本串行保存。单据持有自己的档位编号、天数及合同版本。 */
@Service
class DatabaseAccountRuleSettings implements PaymentTerms {
    private final AccountRuleMapper mapper;
    private final IdGenerator ids;

    DatabaseAccountRuleSettings(AccountRuleMapper mapper, IdGenerator ids) {
        this.mapper = mapper;
        this.ids = ids;
    }

    private AccountPolicyRow policy(boolean lock) {
        var p = mapper.policy(lock);
        if (p == null) throw CreditError.PAYMENT_SETTINGS_MISSING.exception();
        return p;
    }

    @Override
    public Set<String> readOnlyTemplateCodes() {
        // 与退出档位互斥，避免模板已退役后旧窗口仍可发布。
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && !TransactionSynchronizationManager.isCurrentTransactionReadOnly()) policy(true);
        var codes = new HashSet<>(mapper.retired());
        codes.addAll(List.of("CT-01", "CT-02", "CT-03"));
        return Set.copyOf(codes);
    }

    @Override
    public boolean cashEnabled(boolean lock) {
        return mapper.cashEnabled(lock);
    }

    @Override
    public CheckoutPolicy checkoutPolicy(boolean lock) {
        var checkout = mapper.checkoutPolicy(lock);
        if (checkout == null) {
            throw CreditError.PAYMENT_SETTINGS_MISSING.exception();
        }
        return checkout;
    }

    @Override
    public String defaultCode() {
        return policy(false).defaultTermCode();
    }

    @Override
    @Transactional(readOnly = true)
    public AccountSettings read() {
        var p = policy(false);
        // 与结算查询相同，关闭时按原价展示。读取不改写库内历史参数。
        var discount = p.cashDiscountEnabled() ? p.cashDiscount() : BigDecimal.TEN;
        return new AccountSettings(p.version(), p.cashDiscountEnabled(), discount, p.accountLimit(), p.remindDays(),
                p.defaultTermCode(), mapper.modes(),
                new AccountSettings.Risk(p.riskBasis(), p.basisConfirmed(), p.stageOneDays(), p.stageTwoDays()));
    }

    @Override
    @Transactional
    public void saveRisk(RiskChange r, long actor) {
        if (r == null || r.version() == null) {
            throw CreditError.RISK_VERSION_REQUIRED.field("version");
        }
        if (!("OVERDUE".equals(r.basis()) || "AGING".equals(r.basis()))) {
            throw CreditError.RISK_BASIS_REQUIRED.field("basis");
        }
        if (r.basisConfirmed() == null) {
            throw CreditError.RISK_CONFIRMATION_REQUIRED.field("basisConfirmed");
        }
        if (r.stageOneDays() == null || r.stageOneDays() < 1 || r.stageOneDays() >= 89) {
            throw CreditError.RISK_FIRST_DAYS_INVALID.field("stageOneDays");
        }
        if (r.stageTwoDays() == null || r.stageOneDays() >= r.stageTwoDays() || r.stageTwoDays() >= 90) {
            throw CreditError.RISK_SECOND_DAYS_INVALID.field("stageTwoDays");
        }
        if (policy(true).version() != r.version()) throw conflict();
        archive(r.version());
        verify(mapper.risk(r, actor), 1);
    }

    @Override
    @Transactional
    public List<Mode> save(Change change, long actor) {
        if (change == null || change.version() == null) {
            throw CreditError.TERMS_VERSION_REQUIRED.field("version");
        }
        if (change.modes() == null || change.modes().size() < 2 || change.modes().size() > 32) {
            throw CreditError.TERM_COUNT_INVALID.field("modes");
        }
        var storedPolicy = policy(true);
        if (storedPolicy.version() != change.version()) throw conflict();
        // 已停用的旧精度折数不能作为新启用折扣的精度豁免。
        boolean enabling = !storedPolicy.cashDiscountEnabled() && Boolean.TRUE.equals(change.cashDiscountEnabled());
        validatePolicy(change, enabling ? null : storedPolicy.cashDiscount());
        var remaining = new LinkedHashMap<String, Mode>();
        for (var m : mapper.modes()) remaining.put(m.termCode(), m);
        var days = new HashSet<Integer>();
        var newRows = new ArrayList<AccountRuleMapper.NewTerm>();
        var updates = new ArrayList<Mode>();
        String preferred = null;
        for (int i = 0; i < change.modes().size(); i++) {
            Draft draft = change.modes().get(i);
            String path = "modes[" + i + "]";
            String row = "第 " + (i + 1) + " 个支付档位";
            if (draft == null) throw CreditError.TERM_REQUIRED.row(path, row);
            if (draft.name() == null || draft.name().isBlank() || draft.name().strip().length() > 30) {
                throw CreditError.TERM_NAME_INVALID.row(path + ".name", row);
            }
            if (draft.enabled() == null) throw CreditError.TERM_ENABLED_REQUIRED.row(path + ".enabled", row);
            if (draft.preferred() == null) throw CreditError.TERM_DEFAULT_REQUIRED.row(path + ".preferred", row);
            if (draft.days() == null) throw CreditError.TERM_DAYS_REQUIRED.row(path + ".days", row);
            String code = draft.termCode();
            String name = draft.name().strip();
            int count = draft.days();
            if ("CASH".equals(code) ? count != 0 : count < 1 || count > 30) {
                throw "CASH".equals(code)
                        ? CreditError.CASH_DAYS_INVALID.row(path + ".days", row)
                        : CreditError.TERM_DAYS_INVALID.row(path + ".days", row);
            }
            if (!"COD".equals(code) && !days.add(count)) {
                throw CreditError.TERM_DAYS_REPEATED.row(path + ".days", row);
            }
            if (code == null) {
                var term = AccountRuleMapper.NewTerm.create(ids.nextId(), name, count, draft.enabled());
                code = term.value().termCode();
                newRows.add(term);
            } else {
                Mode stored = remaining.remove(code);
                if (stored == null) {
                    throw CreditError.TERM_CODE_INVALID.row(path + ".termCode", row);
                }
                if (!stored.name().equals(name)) {
                    throw CreditError.TERM_NAME_FROZEN.row(path + ".name", row);
                }
                if (!"COD".equals(code) && stored.days() != count) {
                    throw CreditError.TERM_DAYS_FROZEN.row(path + ".days", row);
                }
                if (stored.enabled() != draft.enabled() || count != stored.days()) {
                    updates.add(new Mode(code, name, count, draft.enabled(), stored.templateCode()));
                }
            }
            if (draft.preferred()) {
                if (preferred != null || !draft.enabled()) {
                    throw CreditError.DEFAULT_TERM_INVALID.field(path + ".preferred");
                }
                preferred = code;
            }
        }
        if (preferred == null) throw CreditError.DEFAULT_TERM_REQUIRED.field("modes");
        if (remaining.containsKey("CASH") || remaining.containsKey("COD")) {
            throw CreditError.BASIC_TERM_REQUIRED.field("modes");
        }
        archive(change.version());
        verify(mapper.choose(change, preferred, actor), 1);
        if (!remaining.isEmpty()) verify(mapper.retire(List.copyOf(remaining.keySet()), actor), remaining.size());
        if (!updates.isEmpty()) verify(mapper.change(updates, actor), updates.size());
        if (!newRows.isEmpty()) verify(mapper.create(newRows, actor), newRows.size());
        return newRows.stream().map(AccountRuleMapper.NewTerm::value).toList();
    }

    /** 两个入口共用主策略版本。持有当前行锁时归档原值，后续更新失败时一并回滚。 */
    private void archive(long version) {
        verify(mapper.archive(ids.nextId(), version), 1);
    }

    private static void validatePolicy(Change change, BigDecimal previousRate) {
        // 兼容仅保存档位的旧客户端，不触碰其未提交的运营参数。
        var rate = change.cashDiscount();
        var days = change.remindDays();
        if (change.cashDiscountEnabled() == null && rate == null && change.accountLimit() == null && days == null) {
            return;
        }
        if (change.cashDiscountEnabled() == null) {
            throw CreditError.DISCOUNT_SWITCH_REQUIRED.field("cashDiscountEnabled");
        }
        // 旧版允许两位折数。仅原样保留已锁定的旧值，不把历史折扣改写到相邻档位。
        boolean unchanged = rate != null && previousRate != null && rate.compareTo(previousRate) == 0;
        if (!unchanged && (rate == null || rate.compareTo(BigDecimal.ONE) < 0
                || rate.compareTo(BigDecimal.TEN) > 0 || rate.stripTrailingZeros().scale() > 1)) {
            throw CreditError.CASH_DISCOUNT_INVALID.field("cashDiscount");
        }
        validateLimit(change.accountLimit());
        if (days == null || days.signum() < 0 || days.compareTo(BigDecimal.valueOf(30)) > 0
                || days.stripTrailingZeros().scale() > 0) {
            throw CreditError.REMINDER_DAYS_INVALID.field("remindDays");
        }
    }

    static void validateLimit(BigDecimal limit) {
        if (limit == null || limit.signum() < 0 || limit.compareTo(BigDecimal.TEN.pow(16)) >= 0
                || limit.stripTrailingZeros().scale() > 2) {
            throw CreditError.CREDIT_LIMIT_INVALID.field("accountLimit");
        }
    }

    private static void verify(int actual, int expected) {
        if (actual != expected) throw conflict();
    }

    private static BizException conflict() {
        return CreditError.SETTINGS_STALE.exception();
    }
}
