package com.rigour.mall.web.admin.finance;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 仅允许编辑待开票资料。
 *
 * @param title 开票抬头。
 * @param taxNo 纳税人识别号。
 * @param receiveEmail 电子票接收邮箱。
 * @param invoiceType 票种编码。
 * @param taxRate 税率编码。
 * @param version 申请版本。
 */
public record InvoiceEditInput(
        @Schema(description = "开票抬头，最多 100 字。历史超长值可原样保留。") String title,
        @Schema(description = "纳税人识别号，8 至 32 位字母数字，专票必填。") String taxNo,
        @Schema(description = "电子票接收邮箱，最多 120 字。历史超长值可原样保留。") String receiveEmail,
        @Schema(description = "票种编码。") String invoiceType,
        @Schema(description = "税率编码。") String taxRate,
        @Schema(description = "申请版本。") long version) {}
