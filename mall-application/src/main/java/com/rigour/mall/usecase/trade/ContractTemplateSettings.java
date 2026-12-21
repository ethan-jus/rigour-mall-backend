package com.rigour.mall.usecase.trade;

import com.rigour.mall.contract.api.TemplateEdition;
import com.rigour.mall.contract.api.TemplateManagement;
import com.rigour.mall.contract.api.TemplateProfile;
import com.rigour.mall.credit.api.PaymentTerms;
import com.rigour.mall.foundation.BizException;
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
    public TemplateProfile confirm(String code, int version, String content, String sealImage,
                                   boolean removeSeal, long actor) {
        requireEditable(code, version);
        return decorate(templates.confirm(code, version, content, sealImage, removeSeal, actor), false);
    }

    @Transactional
    public TemplateProfile publish(String code, int version, long id, long actor) {
        requireEditable(code, version);
        var edition = templates.profile(code).candidate();
        if (edition == null || !Long.toString(id).equals(edition.versionId())) throw BizException.stateConflict("请先确认当前模板的待生效版本");
        var missing = AgreementContent.unavailableAtCheckout(edition.content());
        if (!missing.isEmpty()) {
            throw BizException.badRequest("content", "新单签署前无法确定" + String.join("、", missing) + "，请调整正文后重新确认");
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
            throw BizException.stateConflict("历史账期对应的合同模板只可查阅");
        }
        if (version != profile.version()) {
            throw BizException.versionConflict("合同配置已更新，请刷新后确认");
        }
    }

    private TemplateProfile decorate(TemplateProfile p, boolean historical) {
        return new TemplateProfile(p.templateCode(), p.title(), p.version(), sign(p.active()), sign(p.candidate()),
                p.variables(), historical);
    }

    private TemplateEdition sign(TemplateEdition e) {
        return e == null ? null : new TemplateEdition(e.versionId(), e.versionNo(), e.status(), e.content(),
                e.sealFileKey(), e.activatedAt(), files.sealUrl(e.sealFileKey()), e.confirmedAt());
    }
}
