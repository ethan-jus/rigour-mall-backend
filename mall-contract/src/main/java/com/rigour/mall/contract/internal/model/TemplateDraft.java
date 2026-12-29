package com.rigour.mall.contract.internal.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * 待生效版本，历史正文绝不覆盖。
 *
 * @param id 雪花主键。
 * @param templateCode 主档编码。
 * @param versionNo 递增版本号。
 * @param title 确认时的标题。
 * @param sellerName 本版合同的乙方（供货方）名称。
 * @param contentHtml 确认时的正文。
 * @param sealImage 沿用的私有电子章 JSON 引用，url 为空串。
 * @param status 初始状态为待生效。
 * @param createdBy 确认人员工编号。
 */
@TableName("contract_template_version")
public record TemplateDraft(
        @TableId(type = IdType.INPUT) Long id,
        String templateCode,
        int versionNo,
        String title,
        String contentHtml,
        String sellerName,
        String sealImage,
        String status,
        long createdBy) {}
