package com.rigour.mall.finance.api.invoice;

/**
 * 开票资料。
 *
 * @param title 开票抬头。
 * @param taxNo 纳税人识别号。
 * @param receiveEmail 电子票接收邮箱。
 * @param invoiceType 票种编码。
 * @param taxRate 税率编码。
 */
public record InvoiceProfile(
        String title,
        String taxNo,
        String receiveEmail,
        String invoiceType,
        String taxRate) {}
