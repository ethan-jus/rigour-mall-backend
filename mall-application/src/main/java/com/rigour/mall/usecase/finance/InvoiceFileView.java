package com.rigour.mall.usecase.finance;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/**
 * 按本次请求重新签发的原件。
 *
 * @param versionNo 版本号。
 * @param fileName 文件名。
 * @param url 限时预览地址。
 * @param uploadedAt 上传时间。
 * @param invoiceNo 该版原件票面号码，未登记为空。
 * @param issuedAt 该版开具日期，未登记为空。
 * @param uploadedByName 该版本上传人姓名，历史缺失时为空。
 * @param current 当前原件。
 */
public record InvoiceFileView(
        @Schema(description = "版本号。") int versionNo,
        @Schema(description = "文件名。") String fileName,
        @Schema(description = "限时预览地址。") String url,
        @Schema(description = "上传时间。") Instant uploadedAt,
        @Schema(description = "该版原件票面号码，未登记为空。") String invoiceNo,
        @Schema(description = "该版开具日期，未登记为空。") Instant issuedAt,
        @Schema(description = "该版本上传人姓名，历史缺失时为空。") String uploadedByName,
        @Schema(description = "当前原件。") boolean current) {}
