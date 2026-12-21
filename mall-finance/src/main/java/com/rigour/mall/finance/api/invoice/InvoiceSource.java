package com.rigour.mall.finance.api.invoice;

import java.time.LocalDateTime;

/**
 * 本次登记的原件。
 *
 * @param invoiceNo 唯一票据编号。
 * @param printedNo 线下票面号码，未登记为空。
 * @param issuedAt 开具时间（UTC）。
 * @param fileName 原件文件名。
 * @param fileRef 私桶文件引用。
 * @param fileSize 该版本字节数，历史未记录时为空。
 */
public record InvoiceSource(
        String invoiceNo,
        String printedNo,
        LocalDateTime issuedAt,
        String fileName,
        String fileRef,
        Integer fileSize) {
    /** 保留历史无大小原件导入入口。 */
    public InvoiceSource(String invoiceNo, String printedNo, LocalDateTime issuedAt, String fileName, String fileRef) {
        this(invoiceNo, printedNo, issuedAt, fileName, fileRef, null);
    }
}
