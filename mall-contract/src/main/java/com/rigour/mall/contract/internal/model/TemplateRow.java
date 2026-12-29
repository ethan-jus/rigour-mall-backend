package com.rigour.mall.contract.internal.model;

import com.rigour.mall.contract.api.TemplateState;
import java.time.LocalDateTime;

/**
 * 模板与待确认或生效版本的批量投影。
 *
 * @param templateCode 模板编码。
 * @param title 模板标题。
 * @param version 主档版本。
 * @param id 合同版本主键。
 * @param versionNo 模板内版本号。
 * @param status 模板状态。
 * @param sellerName 本版合同的乙方（供货方）名称。
 * @param contentHtml 历史及当前确认的正文。
 * @param sealImageKey 合同印章对象键。
 * @param activatedAt 生效时间，协调世界时。
 * @param sealImage 原电子章的 JSON 引用，仅用于复制到新模板版本。
 * @param confirmedAt 确认保存本版正文的时间，协调世界时，无确认人时为空。
 */
public record TemplateRow(
        String templateCode,
        String title,
        int version,
        Long id,
        Integer versionNo,
        TemplateState status,
        String contentHtml,
        String sellerName,
        String sealImageKey,
        LocalDateTime activatedAt,
        String sealImage,
        LocalDateTime confirmedAt) {}
