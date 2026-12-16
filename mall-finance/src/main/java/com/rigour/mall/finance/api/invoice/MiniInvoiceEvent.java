package com.rigour.mall.finance.api.invoice;

import java.time.LocalDateTime;

/**
 * 会员可见的办理节点，不包含操作员工及内部备注。
 *
 * @param eventType 提交、退补、重新提交或财务登记事件编码。
 * @param occurredAt 节点发生时间（UTC）。
 */
public record MiniInvoiceEvent(String eventType, LocalDateTime occurredAt) {}
