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
 * @param current 当前原件。
 */
public record InvoiceFileView(
        @Schema(description = "版本号。") int versionNo,
        @Schema(description = "文件名。") String fileName,
        @Schema(description = "限时预览地址。") String url,
        @Schema(description = "上传时间。") Instant uploadedAt,
        @Schema(description = "当前原件。") boolean current) {}
