package com.rigour.mall.finance.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 后台订单已关联的财务应收资料。
 *
 * @param orderId 对应商城订单内部ID。
 * @param receivableNo 应收业务编号。
 * @param status 财务应收状态。
 * @param receivableAmount 原始应收金额，人民币元。
 * @param adjustedAmount 已调整减少的应收金额，人民币元。
 * @param receivedAmount 已有效核销金额，人民币元。
 * @param dueDate 财务登记的实际到期日期。
 * @param clubCode 原始应收归属俱乐部，个人现金单为空。
 * @param settledAt 有效核销足额时的最后核销时间（UTC），缺少凭据时为空。
 */
public record OrderReceivableFact(long orderId, String receivableNo, String status, BigDecimal receivableAmount,
                                  BigDecimal adjustedAmount, BigDecimal receivedAmount, LocalDate dueDate,
                                  String clubCode, LocalDateTime settledAt) {}
