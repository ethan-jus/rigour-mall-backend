package com.rigour.mall.finance.api.invoice;

import java.time.LocalDateTime;

/**
 * 本次登记的原件。
 *
 * @param invoiceNo 唯一票据编号。
 * @param issuedAt 开具时间（UTC）。
 * @param fileName 原件文件名。
 * @param fileRef 私桶文件引用。
 */
public record InvoiceSource(
        String invoiceNo,
        LocalDateTime issuedAt,
        String fileName,
        String fileRef) {}
