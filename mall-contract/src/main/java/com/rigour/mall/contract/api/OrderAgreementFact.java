package com.rigour.mall.contract.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 后台订单列表使用的合同关联事实。
 *
 * @param orderId 对应商城订单内部ID。
 * @param status 当前合同状态，含待签和作废。
 * @param dueDate 合同冻结的账期到期日期。
 * @param clubCode 签约俱乐部编号。
 * @param signer 合同签署人会员编号。
 * @param amount 签署时的整单应付金额（元），不随退货冲减。
 * @param signedAt 签署时间，UTC。
 * @param receivableOnly 新单按已签合同与应收结算，不操作历史占用。
 * @param creditDays 签约时冻结的账期天数。
 */
public record OrderAgreementFact(long orderId, String status, LocalDate dueDate, String clubCode,
                                 String signer, BigDecimal amount, LocalDateTime signedAt, Integer creditDays, boolean receivableOnly) {}
