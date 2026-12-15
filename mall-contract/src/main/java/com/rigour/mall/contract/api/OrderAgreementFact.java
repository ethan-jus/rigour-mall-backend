package com.rigour.mall.contract.api;

import java.time.LocalDate;

/**
 * 后台订单列表使用的合同关联事实。
 *
 * @param orderId 对应商城订单内部ID。
 * @param status 当前合同状态，含待签和作废。
 * @param dueDate 合同冻结的账期到期日期。
 */
public record OrderAgreementFact(long orderId, String status, LocalDate dueDate) {}
