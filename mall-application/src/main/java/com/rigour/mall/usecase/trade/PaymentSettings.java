package com.rigour.mall.usecase.trade;

import com.rigour.mall.contract.api.CheckoutContracts;
import com.rigour.mall.contract.api.TemplateManagement;
import com.rigour.mall.credit.api.AccountSettings;
import com.rigour.mall.credit.api.PaymentTerms;
import com.rigour.mall.trade.api.TradeError;
import java.util.LinkedHashMap;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 保存动态账期及其专属合同模板，同一事务失败时一起回滚。 */
@Service
public class PaymentSettings {
    private final PaymentTerms terms;
    private final TemplateManagement templates;

    private final CheckoutContracts contracts;

    PaymentSettings(PaymentTerms terms, TemplateManagement templates, CheckoutContracts contracts) {
        this.contracts = contracts;
        this.terms = terms;
        this.templates = templates;
    }

    /** 仅返回生效版本对应的档位，不为账期操作人开放模板、正文或印章。 */
    @Transactional(readOnly = true)
    public AccountSettings read() {
        return withContracts(terms.read());
    }

    private AccountSettings withContracts(AccountSettings rules) {
        var codes = rules.modes().stream().map(AccountSettings.Mode::templateCode)
                .filter(java.util.Objects::nonNull).distinct().toList();
        var active = contracts.activeTemplates(codes).stream().map(t -> t.templateCode()).collect(Collectors.toSet());
        var ready = rules.modes().stream().filter(m -> m.templateCode() != null && active.contains(m.templateCode()))
                .map(AccountSettings.Mode::termCode).toList();
        return new AccountSettings(rules.version(), rules.cashDiscountEnabled(), rules.cashDiscount(), rules.accountLimit(),
                rules.remindDays(), rules.defaultTermCode(), rules.modes(), rules.risk(), ready);
    }

    @Transactional
    public AccountSettings save(PaymentTerms.Change change, long actor) {
        var before = terms.read();
        var titles = new LinkedHashMap<String, String>();
        for (var item : terms.save(change, actor)) titles.put(item.templateCode(), item.name() + "采购合同");
        if (!titles.isEmpty()) templates.ensureProfiles(titles, actor);
        var after = terms.read();
        var previous = before.modes().stream().collect(Collectors.toMap(AccountSettings.Mode::termCode, m -> m));
        for (var mode : after.modes()) {
            if (!mode.enabled() || "CASH".equals(mode.termCode())) continue;
            var old = previous.get(mode.termCode());
            if (old == null) throw TradeError.NEW_TERM_MUST_BE_DISABLED.field("modes");
            boolean preferred = mode.termCode().equals(after.defaultTermCode())
                    && !mode.termCode().equals(before.defaultTermCode());
            // 存量未配好合同的档位不会阻止维护其他值，实际报价与下单仍独立复核。
            if (old.enabled() && old.days() == mode.days() && !preferred) continue;
            if (mode.templateCode() == null || contracts.active(mode.templateCode(), true) == null) {
                throw TradeError.TERM_CONTRACT_REQUIRED.exception(
                        TradeError.TERM_CONTRACT_REQUIRED.detail().formatted(mode.name()));
            }
        }
        return withContracts(after);
    }

    @Transactional
    public AccountSettings risk(PaymentTerms.RiskChange change, long actor) {
        terms.saveRisk(change, actor);
        return read();
    }
}
