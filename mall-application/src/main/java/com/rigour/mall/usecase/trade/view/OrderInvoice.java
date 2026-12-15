package com.rigour.mall.usecase.trade.view;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/**
 * 开票摘要。
 *
 * @param status NOT_APPLIED 未申请、PENDING 处理中、ISSUED 已开具、BLOCKED 尚不满足申请条件。
 * @param appliedAt 已记录的申请时间。
 * @param issuedAt 有效票据开具时间。
 * @param previewRef 当前有访问授权时的预览文件。
 * @param downloadRef 当前有访问授权时的下载文件。
 * @param blockedReason 可确认的开票阻止原因。
 */
public record OrderInvoice(
        @Schema(description = "NOT_APPLIED 未申请、PENDING 处理中、ISSUED 已开具、BLOCKED 尚不满足申请条件。") String status,
        @Schema(description = "已记录的申请时间。") Instant appliedAt,
        @Schema(description = "有效票据开具时间。") Instant issuedAt,
        @Schema(description = "当前有访问授权时的预览文件。") OrderFileReference previewRef,
        @Schema(description = "当前有访问授权时的下载文件。") OrderFileReference downloadRef,
        @Schema(description = "可确认的开票阻止原因。") String blockedReason) {}
