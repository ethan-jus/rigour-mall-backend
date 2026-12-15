package com.rigour.mall.finance.api;

import java.time.LocalDateTime;

/**
 * 按已关联订单汇总的开票事实。
 *
 * @param orderId 订单内部 ID。
 * @param appliedAt 有效处理中的最近申请时间，UTC。
 * @param issuedAt 未红冲蓝字票的实际开具时间，UTC。
 */
public record OrderInvoiceRead(
        long orderId,
        LocalDateTime appliedAt,
        LocalDateTime issuedAt) {}
