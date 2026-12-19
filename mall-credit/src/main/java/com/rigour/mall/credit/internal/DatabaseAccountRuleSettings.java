package com.rigour.mall.credit.internal;

import com.rigour.mall.credit.api.AccountSettings;
import com.rigour.mall.credit.api.AccountSettings.Mode;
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
        if (p == null) throw BizException.stateConflict("未找到有效的订单支付设置，请联系管理员");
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
            throw BizException.stateConflict("未找到有效的订单支付设置，请联系管理员");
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
        return new AccountSettings(p.version(), p.cashDiscountEnabled(), p.cashDiscount(), p.accountLimit(), p.remindDays(),
                p.defaultTermCode(), mapper.modes(),
                new AccountSettings.Risk(p.riskBasis(), p.basisConfirmed(), p.stageOneDays(), p.stageTwoDays()));
    }

    @Override
    @Transactional
    public void saveRisk(RiskChange r, long actor) {
        if (r == null || r.version() == null) {
            throw BizException.badRequest("version", "缺少风控设置版本号，请刷新后重试");
        }
        if (!("OVERDUE".equals(r.basis()) || "AGING".equals(r.basis()))) {
            throw BizException.badRequest("basis", "请选择按逾期天数或账龄计算风险");
        }
        if (r.basisConfirmed() == null) {
            throw BizException.badRequest("basisConfirmed", "请指定是否已确认风控口径");
        }
        if (r.stageOneDays() == null || r.stageOneDays() < 1 || r.stageOneDays() >= 89) {
            throw BizException.badRequest("stageOneDays", "第一阶段天数须在 1 至 88 天之间");
        }
        if (r.stageTwoDays() == null || r.stageOneDays() >= r.stageTwoDays() || r.stageTwoDays() >= 90) {
            throw BizException.badRequest("stageTwoDays", "第二阶段天数须大于第一阶段且小于 90 天");
        }
        verify(mapper.risk(r, actor), 1);
    }

    @Override
    @Transactional
    public List<Mode> save(Change change, long actor) {
        if (change == null || change.version() == null) {
            throw BizException.badRequest("version", "缺少账期设置版本号，请刷新后重试");
        }
        if (change.modes() == null || change.modes().size() < 2 || change.modes().size() > 32) {
            throw BizException.badRequest("modes", "请保留现金、货到付款，并最多设置 30 个信用账期");
        }
        validatePolicy(change);
        if (policy(true).version() != change.version()) throw conflict();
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
            if (draft == null) throw BizException.badRequest(path, row + "不能为空");
            if (draft.name() == null || draft.name().isBlank() || draft.name().strip().length() > 30) {
                throw BizException.badRequest(path + ".name", row + "的名称须为 1 至 30 个字符");
            }
            if (draft.enabled() == null) throw BizException.badRequest(path + ".enabled", row + "须选择启用状态");
            if (draft.preferred() == null) throw BizException.badRequest(path + ".preferred", row + "须指定是否默认");
            if (draft.days() == null) throw BizException.badRequest(path + ".days", row + "须填写账期天数");
            String code = draft.termCode();
            String name = draft.name().strip();
            int count = draft.days();
            if ("CASH".equals(code) ? count != 0 : count < 1 || count > 30) {
                throw BizException.badRequest(path + ".days", row + ("CASH".equals(code)
                        ? "为现金支付，天数固定为 0" : "的账期须在 1 至 30 天之间"));
            }
            if (!"COD".equals(code) && !days.add(count)) {
                throw BizException.badRequest(path + ".days", row + "的天数与其他档位重复，请核对");
            }
            if (code == null) {
                var term = AccountRuleMapper.NewTerm.create(ids.nextId(), name, count, draft.enabled());
                code = term.value().termCode();
                newRows.add(term);
            } else {
                Mode stored = remaining.remove(code);
                if (stored == null) {
                    throw BizException.badRequest(path + ".termCode", row + "不存在、已移除或重复，请刷新后核对");
                }
                if (!stored.name().equals(name)) {
                    throw BizException.badRequest(path + ".name", row + "已保存，不能直接修改名称");
                }
                if (!"COD".equals(code) && stored.days() != count) {
                    throw BizException.badRequest(path + ".days", row + "已保存，要修改天数请移除后重新新增信用账期");
                }
                if (stored.enabled() != draft.enabled() || count != stored.days()) {
                    updates.add(new Mode(code, name, count, draft.enabled(), stored.templateCode()));
                }
            }
            if (draft.preferred()) {
                if (preferred != null || !draft.enabled()) {
                    throw BizException.badRequest(path + ".preferred", "只能选择一个已启用的默认支付方式");
                }
                preferred = code;
            }
        }
        if (preferred == null) throw BizException.badRequest("modes", "请选择启用中的默认支付方式");
        if (remaining.containsKey("CASH") || remaining.containsKey("COD")) {
            throw BizException.badRequest("modes", "现金和货到付款为基础支付方式，不能删除");
        }
        verify(mapper.choose(change, preferred, actor), 1);
        if (!remaining.isEmpty()) verify(mapper.retire(List.copyOf(remaining.keySet()), actor), remaining.size());
        if (!updates.isEmpty()) verify(mapper.change(updates, actor), updates.size());
        if (!newRows.isEmpty()) verify(mapper.create(newRows, actor), newRows.size());
        return newRows.stream().map(AccountRuleMapper.NewTerm::value).toList();
    }

    private static void validatePolicy(Change change) {
        // 兼容仅保存档位的旧客户端，不触碰其未提交的运营参数。
        var rate = change.cashDiscount();
        var days = change.remindDays();
        if (change.cashDiscountEnabled() == null && rate == null && change.accountLimit() == null && days == null) {
            return;
        }
        if (change.cashDiscountEnabled() == null) {
            throw BizException.badRequest("cashDiscountEnabled", "请选择是否启用基础现金折扣");
        }
        if (rate == null || rate.signum() <= 0 || rate.compareTo(BigDecimal.TEN) > 0
                || rate.stripTrailingZeros().scale() > 2) {
            throw BizException.badRequest("cashDiscount", "基础现金折扣须为 0.01 至 10 折，最多两位小数");
        }
        validateLimit(change.accountLimit());
        if (days == null || days.signum() < 0 || days.compareTo(BigDecimal.valueOf(30)) > 0
                || days.stripTrailingZeros().scale() > 0) {
            throw BizException.badRequest("remindDays", "到期提醒须为 0 至 30 的整数天数");
        }
    }

    static void validateLimit(BigDecimal limit) {
        if (limit == null || limit.signum() < 0 || limit.compareTo(BigDecimal.TEN.pow(16)) >= 0
                || limit.stripTrailingZeros().scale() > 2) {
            throw BizException.badRequest("accountLimit", "授信额度须为非负金额，最多16位整数和两位小数");
        }
    }

    private static void verify(int actual, int expected) {
        if (actual != expected) throw conflict();
    }

    private static BizException conflict() {
        return BizException.stateConflict("支付与风控设置已更新，请重新打开后再操作");
    }
}
