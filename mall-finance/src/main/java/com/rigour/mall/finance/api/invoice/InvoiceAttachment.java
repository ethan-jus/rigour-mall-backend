package com.rigour.mall.finance.api.invoice;

import java.time.LocalDateTime;

/**
 * 发票原件历史版本。
 *
 * @param versionNo 文件版本号。
 * @param fileName 文件名。
 * @param printedNo 该版票面号码，未登记为空。
 * @param issuedAt 该版开具时间（UTC），未登记为空。
 * @param fileRef 私桶文件引用。
 * @param uploadedAt 上传时间（UTC）。
 * @param uploadedBy 本版原件创建员工 ID，旧版缺失时为空。
 * @param current 是否当前原件。
 */
public record InvoiceAttachment(
        int versionNo,
        String fileName,
        String printedNo,
        LocalDateTime issuedAt,
        String fileRef,
        LocalDateTime uploadedAt,
        Long uploadedBy,
        boolean current) {}
