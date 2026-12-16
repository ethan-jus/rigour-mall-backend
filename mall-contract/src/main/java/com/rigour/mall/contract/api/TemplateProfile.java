package com.rigour.mall.contract.api;

import java.util.List;

/**
 * 运营配置界面所需的合同模板。
 *
 * @param templateCode 模板业务编码。
 * @param title 主档标题。
 * @param version 主档并发版本。
 * @param active 当前生效的模板版本。
 * @param candidate 已确认但尚未生效的版本。
 * @param readOnly 旧版或已退役档位的模板只能查看。
 * @param variables 可用于正文的变量名称。
 */
public record TemplateProfile(
        String templateCode,
        String title,
        int version,
        TemplateEdition active,
        TemplateEdition candidate,
        List<String> variables,
        boolean readOnly) {}
