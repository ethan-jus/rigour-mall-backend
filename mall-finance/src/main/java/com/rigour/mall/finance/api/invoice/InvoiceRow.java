package com.rigour.mall.finance.api.invoice;

import com.rigour.mall.finance.api.InvoiceStatus;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 财务已授权范围内的开票台账。
 *
 * @param requestNo 申请单号，进项按应付单号关联。
 * @param createdAt 申请时间（UTC）。
 * @param businessType 商户订单或供应商账款。
 * @param applicant 申请人的俱乐部编号、会员编号或进项票的供应商编号。
 * @param payableNo 应付单号。
 * @param title 开票抬头。
 * @param taxNo 纳税人识别号。
 * @param receiveEmail 接收邮箱。
 * @param totalAmount 本次开票金额（元）。
 * @param invoiceType 票种字典编码。
 * @param taxRate 税率字典编码。
 * @param status 有效开票状态。
 * @param invoiceNo 发票编号。
 * @param printedNo 线下票面号码，未登记为空。
 * @param issuedAt 票据开具时间（UTC）。
 * @param version 操作版本。
 * @param hasFile 是否有可用原件。
 * @param payableClosed 关联应付单是否已关闭。销项发票为否。
 */
public record InvoiceRow(
        String requestNo,
        LocalDateTime createdAt,
        String businessType,
        String applicant,
        String payableNo,
        String title,
        String taxNo,
        String receiveEmail,
        BigDecimal totalAmount,
        String invoiceType,
        String taxRate,
        InvoiceStatus status,
        String invoiceNo,
        String printedNo,
        LocalDateTime issuedAt,
        long version,
        boolean hasFile,
        boolean payableClosed) {}
