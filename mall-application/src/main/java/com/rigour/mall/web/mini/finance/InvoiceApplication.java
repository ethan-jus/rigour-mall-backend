package com.rigour.mall.web.mini.finance;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
/**
 * 每张商户发票只能关联一个订单。
 *
 * @param orderNos 申请开票的订单编号。
 * @param title 开票抬头。
 * @param taxNo 纳税人识别号。
 * @param receiveEmail 电子票接收邮箱。
 * @param invoiceType 票种编码。
 */
public record InvoiceApplication(
        @ArraySchema(minItems = 1, maxItems = 1, uniqueItems = true,
                arraySchema = @Schema(description = "仅传一个订单编号。不同订单须分别申请。", requiredMode = Schema.RequiredMode.REQUIRED),
                schema = @Schema(type = "string", pattern = "^[A-Za-z0-9_-]{1,32}$")) List<String> orderNos,
        @Schema(description = "开票抬头，最多 100 字。", requiredMode = Schema.RequiredMode.REQUIRED,
                minLength = 1, maxLength = 100, pattern = "\\S") String title,
        @Schema(description = "纳税人识别号，8 至 32 位字母数字，专票必填。", pattern = "^[a-zA-Z0-9]{8,32}$") String taxNo,
        @Schema(description = "电子票接收邮箱，最多 120 字。", maxLength = 120) String receiveEmail,
        @Schema(description = "票种编码。", requiredMode = Schema.RequiredMode.REQUIRED,
                allowableValues = {"VAT_NORMAL", "VAT_SPECIAL"}) String invoiceType) {}
