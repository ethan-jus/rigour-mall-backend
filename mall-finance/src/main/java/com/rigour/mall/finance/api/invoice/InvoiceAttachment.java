package com.rigour.mall.finance.api.invoice;

import java.time.LocalDateTime;

/**
 * 发票原件历史版本。
 *
 * @param versionNo 文件版本号。
 * @param fileName 文件名。
 * @param fileRef 私桶文件引用。
 * @param uploadedAt 上传时间（UTC）。
 * @param current 是否当前原件。
 */
public record InvoiceAttachment(
        int versionNo,
        String fileName,
        String fileRef,
        LocalDateTime uploadedAt,
        boolean current) {}
