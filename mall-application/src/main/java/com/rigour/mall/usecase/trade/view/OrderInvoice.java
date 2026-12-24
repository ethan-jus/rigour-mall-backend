package com.rigour.mall.usecase.trade.view;

import com.rigour.mall.finance.api.InvoiceStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/**
 * 开票摘要。
 *
 * @param status NOT_APPLIED 未申请、PENDING 待开票、ISSUED 已开票。
 * @param businessType 发票业务类型，商城销售订单为 MERCHANT_ORDER。
 * @param invoiceType 有效申请的票种，VAT_NORMAL 普票、VAT_SPECIAL 专票。
 * @param documentType 票据方向，BLUE 蓝字、RED 红字，尚未开具时为空。
 * @param appliedAt 已记录的申请时间。
 * @param issuedAt 有效票据开具时间。
 * @param previewRef 当前有访问授权时的预览文件。
 * @param downloadRef 当前有访问授权时的下载文件。
 * @param blockedReason 可确认的开票阻止原因。
 */
public record OrderInvoice(
        @Schema(description = "NOT_APPLIED 未申请、PENDING 待开票、ISSUED 已开票。", requiredMode = Schema.RequiredMode.REQUIRED)
        InvoiceStatus status,
        @Schema(description = "业务类型，按商户订单号关联的销项发票。", allowableValues = {"MERCHANT_ORDER"},
                nullable = true) String businessType,
        @Schema(description = "票种，VAT_NORMAL 增值税普通发票、VAT_SPECIAL 增值税专用发票。",
                allowableValues = {"VAT_NORMAL", "VAT_SPECIAL"}, nullable = true) String invoiceType,
        @Schema(description = "票据方向，BLUE 蓝字、RED 红字。订单只展示有效蓝票，待开票时为空。",
                allowableValues = {"BLUE", "RED"}, nullable = true) String documentType,
        @Schema(description = "已记录的申请时间。") Instant appliedAt,
        @Schema(description = "有效票据开具时间。") Instant issuedAt,
        @Schema(description = "当前有访问授权时的预览文件。") OrderFileReference previewRef,
        @Schema(description = "当前有访问授权时的下载文件。") OrderFileReference downloadRef,
        @Schema(description = "可确认的开票阻止原因。") String blockedReason,
        @Schema(description = "有效开票申请编号。") String requestNo,
        @Schema(description = "存在有效的开票原件。") boolean hasFile,
        @Schema(description = "已全额红冲且未生成重开申请，无有效下载原件。") boolean fullyReversed,
        @Schema(description = "全额退款或账期全额冲减经核实，净额为零，无需重开。") boolean noReissueNeeded) {}
