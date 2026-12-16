package com.rigour.mall.credit.internal;

import com.rigour.mall.credit.api.AccountSettings;
import com.rigour.mall.credit.api.AccountSettings.Mode;
import com.rigour.mall.credit.api.PaymentTerms;
import com.rigour.mall.credit.internal.model.AccountPolicyRow;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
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
        if (p == null) throw BizException.stateConflict("缺少当前订单支付策略");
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
    public String defaultCode() {
        return policy(false).defaultTermCode();
    }

    @Override
    @Transactional(readOnly = true)
    public AccountSettings read() {
        var p = policy(false);
        return new AccountSettings(p.version(), p.cashDiscount(), p.accountLimit(), p.remindDays(),
                p.defaultTermCode(), mapper.modes(),
                new AccountSettings.Risk(p.riskBasis(), p.basisConfirmed(), p.stageOneDays(), p.stageTwoDays()));
    }

    @Override
    @Transactional
    public void saveRisk(RiskChange r, long actor) {
        if (r == null || r.version() == null || r.basisConfirmed() == null
                || !("OVERDUE".equals(r.basis()) || "AGING".equals(r.basis()))
                || r.stageOneDays() == null || r.stageTwoDays() == null || r.stageOneDays() < 1
                || r.stageOneDays() >= r.stageTwoDays() || r.stageTwoDays() >= 90) {
            throw BizException.badRequest("请选择风控口径，并满足 1 ≤ 第一阶段 < 第二阶段 < 90 天");
        }
        verify(mapper.risk(r, actor), 1);
    }

    @Override
    @Transactional
    public List<Mode> save(Change change, long actor) {
        if (change == null || change.version() == null || change.modes() == null
                || change.modes().size() < 2 || change.modes().size() > 32) {
            throw BizException.badRequest("须提交现金、货到付款和最多30个信用账期");
        }
        if (policy(true).version() != change.version()) throw conflict();
        var remaining = new LinkedHashMap<String, Mode>();
        for (var m : mapper.modes()) remaining.put(m.termCode(), m);
        var days = new HashSet<Integer>();
        var newRows = new ArrayList<AccountRuleMapper.NewTerm>();
        var updates = new ArrayList<Mode>();
        String preferred = null;
        for (Draft draft : change.modes()) {
            if (draft == null || draft.days() == null || draft.name() == null || draft.name().isBlank()
                    || draft.name().strip().length() > 30 || draft.enabled() == null || draft.preferred() == null) {
                throw BizException.badRequest("模式名称须为1至30字，天数、启用及默认标志必填");
            }
            String code = draft.termCode();
            String name = draft.name().strip();
            int count = draft.days();
            if ("CASH".equals(code) ? count != 0 : count < 1 || count > 30) {
                throw BizException.badRequest("现金固定0天，货到付款及信用账期均为1至30天");
            }
            if (!"COD".equals(code) && !days.add(count)) throw BizException.badRequest("信用账期天数不能重复");
            if (code == null) {
                long id = ids.nextId();
                code = "TERM" + id;
                newRows.add(new AccountRuleMapper.NewTerm(id,
                        new Mode(code, name, count, draft.enabled(), "CT-TERM-" + id)));
            } else {
                Mode stored = remaining.remove(code);
                if (stored == null || !stored.name().equals(name)
                        || (!"COD".equals(code) && stored.days() != count)) {
                    throw BizException.badRequest("未知、重复或已退役档位，已保存的信用账期请删除后重新新增");
                }
                if (stored.enabled() != draft.enabled() || count != stored.days()) {
                    updates.add(new Mode(code, name, count, draft.enabled(), stored.templateCode()));
                }
            }
            if (draft.preferred()) {
                if (preferred != null || !draft.enabled()) throw BizException.badRequest("只能选择一个已启用的默认支付方式");
                preferred = code;
            }
        }
        if (preferred == null) throw BizException.badRequest("请选择启用中的默认支付方式");
        if (remaining.containsKey("CASH") || remaining.containsKey("COD")) {
            throw BizException.badRequest("现金和货到付款为基础支付方式，只能启停");
        }
        verify(mapper.choose(change.version(), preferred, actor), 1);
        if (!remaining.isEmpty()) verify(mapper.retire(List.copyOf(remaining.keySet()), actor), remaining.size());
        if (!updates.isEmpty()) verify(mapper.change(updates, actor), updates.size());
        if (!newRows.isEmpty()) verify(mapper.create(newRows, actor), newRows.size());
        return newRows.stream().map(AccountRuleMapper.NewTerm::value).toList();
    }

    private static void verify(int actual, int expected) {
        if (actual != expected) throw conflict();
    }

    private static BizException conflict() {
        return BizException.stateConflict("支付与风控设置已更新，请重新打开后再操作");
    }
}
