package com.rigour.mall.usecase.trade;

import com.rigour.mall.contract.api.TemplateManagement;
import com.rigour.mall.credit.api.AccountSettings;
import com.rigour.mall.credit.api.PaymentTerms;
import java.util.LinkedHashMap;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 保存动态账期及其专属合同模板，同一事务失败时一起回滚。 */
@Service
public class PaymentSettings {
    private final PaymentTerms terms;
    private final TemplateManagement templates;

    PaymentSettings(PaymentTerms terms, TemplateManagement templates) {
        this.terms = terms;
        this.templates = templates;
    }

    @Transactional
    public AccountSettings save(PaymentTerms.Change change, long actor) {
        var titles = new LinkedHashMap<String, String>();
        for (var item : terms.save(change, actor)) titles.put(item.templateCode(), item.name() + "采购合同");
        if (!titles.isEmpty()) templates.ensureProfiles(titles, actor);
        return terms.read();
    }

    @Transactional
    public AccountSettings risk(PaymentTerms.RiskChange change, long actor) {
        terms.saveRisk(change, actor);
        return terms.read();
    }
}
