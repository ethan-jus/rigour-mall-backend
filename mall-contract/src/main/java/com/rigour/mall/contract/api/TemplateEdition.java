package com.rigour.mall.contract.api;

import java.time.Instant;

/**
 * 合同模板的一个不可变正文版本。
 *
 * @param versionId 版本主键字符串。
 * @param versionNo 模板内递增的版本号。
 * @param status 确认及生效状态。
 * @param sellerName 本版合同的乙方（供货方）名称。
 * @param content 纯文本合同正文，变量在生成合同时替换。
 * @param sealFileKey 既有企业章对象键，无章为空。
 * @param activatedAt 实际生效时间，未生效为空。
 * @param sealUrl 当前请求授权的私桶电子章临时地址。
 * @param confirmedAt 本版正文确认保存时间，历史版本缺少确认人时为空。
 */
public record TemplateEdition(
        String versionId,
        int versionNo,
        TemplateState status,
        String content,
        String sellerName,
        String sealFileKey,
        Instant activatedAt,
        String sealUrl,
        Instant confirmedAt) {}
