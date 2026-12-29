package com.rigour.mall.usecase.trade;

import com.rigour.mall.contract.api.TemplateEdition;
import com.rigour.mall.contract.api.TemplateManagement;
import com.rigour.mall.contract.api.TemplateProfile;
import com.rigour.mall.credit.api.PaymentTerms;
import com.rigour.mall.trade.api.TradeError;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 合同按支付档位隔离。模板配置权限在接口入口校验，历史档位在服务端一律只读。 */
@Service
public class ContractTemplateSettings {
    private final TemplateManagement templates;
    private final PaymentTerms terms;
    private final OrderContractFiles files;

    ContractTemplateSettings(TemplateManagement templates, PaymentTerms terms, OrderContractFiles files) {
        this.templates = templates;
        this.terms = terms;
        this.files = files;
    }

    /** 批量查询模板及只读档位，不在循环内访问数据库。 */
    @Transactional(readOnly = true)
    public List<TemplateProfile> profiles() {
        var retired = terms.readOnlyTemplateCodes();
        return templates.profiles().stream().map(p -> decorate(p, retired.contains(p.templateCode()))).toList();
    }

    @Transactional(readOnly = true)
    public TemplateProfile profile(String code) {
        var profile = templates.profile(code);
        return decorate(profile, terms.readOnlyTemplateCodes().contains(profile.templateCode()));
    }

    @Transactional(readOnly = true)
    public TemplateEdition edition(String code, long id) {
        return sign(templates.edition(code, id));
    }

    @Transactional
    public TemplateProfile confirm(String code, int version, String content, String sellerName, String sealImage,
                                   boolean removeSeal, long actor) {
        requireEditable(code, version);
        return decorate(templates.confirm(code, version, content, sellerName, sealImage, removeSeal, actor), false);
    }

    @Transactional
    public TemplateProfile publish(String code, int version, long id, long actor) {
        requireEditable(code, version);
        var edition = templates.profile(code).candidate();
        if (edition == null || !Long.toString(id).equals(edition.versionId())) throw TradeError.TEMPLATE_DRAFT_REQUIRED.exception();
        var missing = AgreementContent.unavailableAtCheckout(edition.content());
        if (!missing.isEmpty()) {
            throw TradeError.TEMPLATE_VARIABLES_UNAVAILABLE.field("content",
                    TradeError.TEMPLATE_VARIABLES_UNAVAILABLE.detail().formatted(String.join("、", missing)));
        }
        return decorate(templates.publish(code, version, id, actor), false);
    }

    /** 使用主档返回的真实编码核对，避免数据库不区分大小写而绕开历史模板限制。 */
    @Transactional(readOnly = true)
    public long uploadOwner(String code, int version) {
        requireEditable(code, version);
        return templates.profileId(code);
    }

    private void requireEditable(String code, int version) {
        var retired = terms.readOnlyTemplateCodes();
        var profile = templates.profile(code);
        if (retired.contains(profile.templateCode())) {
            throw TradeError.TEMPLATE_HISTORY_READ_ONLY.exception();
        }
        if (version != profile.version()) {
            throw TradeError.TEMPLATE_VERSION_CHANGED.exception();
        }
    }

    private TemplateProfile decorate(TemplateProfile p, boolean historical) {
        return new TemplateProfile(p.templateCode(), p.title(), p.version(), sign(p.active()), sign(p.candidate()),
                p.variables(), historical);
    }

    private TemplateEdition sign(TemplateEdition e) {
        return e == null ? null : new TemplateEdition(e.versionId(), e.versionNo(), e.status(), e.content(), e.sellerName(),
                e.sealFileKey(), e.activatedAt(), files.sealUrl(e.sealFileKey()), e.confirmedAt());
    }
}
