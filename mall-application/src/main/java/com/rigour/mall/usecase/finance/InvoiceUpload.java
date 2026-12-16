package com.rigour.mall.usecase.finance;

import java.time.LocalDate;

/**
 * 校验过的上传内容。
 *
 * @param invoiceNo 可选票号。
 * @param issuedAt 开票日期。
 * @param fileName 安全文件名。
 * @param digest 文件校验摘要。
 * @param version 表单版本。
 */
public record InvoiceUpload(
        String invoiceNo,
        LocalDate issuedAt,
        String fileName,
        String digest,
        long version) {}
