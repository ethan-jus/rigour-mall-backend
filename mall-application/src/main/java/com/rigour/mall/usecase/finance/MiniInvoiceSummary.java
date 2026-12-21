package com.rigour.mall.usecase.finance;

import com.rigour.mall.finance.api.InvoiceStatus;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** 小程序申请记录。每份申请返回一行，不返回税号、邮箱、内部票号或文件引用。 */
public record MiniInvoiceSummary(
        @Schema(description = "开票申请单号。") String requestNo,
        @Schema(description = "申请时间（UTC）。") Instant createdAt,
        @Schema(description = "采购俱乐部编号，个人单为空。") String clubCode,
        @Schema(description = "开票抬头。") String title,
        @Schema(description = "开票类型字典编码。") String invoiceType,
        @Schema(description = "申请开票金额（元）。") BigDecimal totalAmount,
        @Schema(description = "有效申请的状态。", allowableValues = {"PENDING", "ISSUED"}) InvoiceStatus status,
        @Schema(description = "当前原件票面号码，未登记为空。", maxLength = 100) String invoiceNo,
        @Schema(description = "当前票面开具时间（UTC），未登记为空。") Instant issuedAt,
        @Schema(description = "是否可下载当前原件，已开票但缺少附件时为 false。") boolean hasFile,
        @ArraySchema(minItems = 1, maxItems = 1, arraySchema = @Schema(description = "本人申请关联的唯一销售订单编号。关联异常的申请不向会员展示。"),
                schema = @Schema(implementation = String.class)) List<String> orderNos) {}
