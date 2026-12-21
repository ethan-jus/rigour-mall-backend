package com.rigour.mall.finance.api;

import java.time.LocalDateTime;

/**
 * 订单当前有效开票事实，票种与申请时间来自同一份申请。
 *
 * @param hasFile 是否存在可预览的当前原件。
 * @param requestNo 有效申请号，用于按权限重新查询原件。
 * @param applicantUserNo 原申请人的会员编号，内部核验使用。
 * @param applicantClubCode 原申请的采购主体，个人订单为空。
 * @param orderId 本次授权的订单内部 ID，用于批量归并。
 * @param status PENDING 待开票或 ISSUED 已开票。
 * @param invoiceType 申请票种，VAT_NORMAL 普票、VAT_SPECIAL 专票。
 * @param documentType 票据方向，BLUE 蓝字、RED 红字。待开票时为空，红冲票不计入有效开票。
 * @param appliedAt 本次有效申请的提交时间，UTC。
 * @param issuedAt 未红冲蓝字票的实际开具时间，UTC。待开票时为空。
 */
public record OrderInvoiceRead(
        long orderId,
        InvoiceStatus status,
        String invoiceType,
        String documentType,
        LocalDateTime appliedAt,
        LocalDateTime issuedAt,
        String requestNo,
        boolean hasFile, String applicantUserNo, String applicantClubCode) {}
