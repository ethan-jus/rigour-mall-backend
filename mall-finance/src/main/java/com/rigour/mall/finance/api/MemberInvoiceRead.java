package com.rigour.mall.finance.api;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 用户或俱乐部档案中一份开票申请与一个关联订单的开票事实。
 *
 * @param requestNo 开票申请单号。
 * @param title 发票抬头。
 * @param totalAmount 整份申请金额，人民币元，不能按订单行重复累加。
 * @param invoiceType VAT_NORMAL 普票、VAT_SPECIAL 专票。
 * @param status 本申请的有效开票状态，拒绝、取消和红冲记录为空。
 * @param createdAt 开票申请时间，UTC。
 * @param orderNo 关联的销售订单号，未关联时为空。
 */
public record MemberInvoiceRead(String requestNo, String title, BigDecimal totalAmount, String invoiceType,
                                InvoiceStatus status, LocalDateTime createdAt, String orderNo) {}
