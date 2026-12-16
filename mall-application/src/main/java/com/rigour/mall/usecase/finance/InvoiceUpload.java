package com.rigour.mall.usecase.finance;

import java.time.LocalDate;

/**
 * 校验过的上传内容。
 *
 * @param invoiceNo 可选票号。
 * @param issuedAt 开票日期。
 * @param numberProvided 是否提交了票面号码，空字符串表示清空。
 * @param dateProvided 是否提交了开票日期，空字符串表示清空。
 * @param fileName 安全文件名。
 * @param digest 文件校验摘要。
 * @param version 表单版本。
 */
public record InvoiceUpload(
        String invoiceNo,
        LocalDate issuedAt,
        boolean numberProvided,
        boolean dateProvided,
        String fileName,
        String digest,
        long version) {}
