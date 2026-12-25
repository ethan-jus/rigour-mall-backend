package com.rigour.mall.usecase.trade;

import com.rigour.mall.contract.api.CheckoutContracts;
import com.rigour.mall.contract.api.TemplateManagement;
import com.rigour.mall.credit.api.AccountSettings;
import com.rigour.mall.credit.api.PaymentTerms;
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
        var titles = new LinkedHashMap<String, String>();
        for (var item : terms.save(change, actor)) titles.put(item.templateCode(), item.name() + "采购合同");
        if (!titles.isEmpty()) templates.ensureProfiles(titles, actor);
        // 管理端可以预先配置默认档位。小程序只提供已生效合同，签约及下单还要独立校验。
        return read();
    }

    @Transactional
    public AccountSettings risk(PaymentTerms.RiskChange change, long actor) {
        terms.saveRisk(change, actor);
        return read();
    }
}
