package com.rigour.mall.finance.api.ledger;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 仅返回有余额的应收，用订单实际支付方式核对账期欠款与逾期笔数。
 *
 * @param id 批次读取游标。
 * @param orderNo 关联销售订单编号。
 * @param unpaid 尚未核销金额。
 * @param dueDate 到期日期。
 * @param open 是否仍有待收余额。
 * @param clubCode 应收所属俱乐部。
 * @param originalAmount 原始应收，与成交金额匹配后才计算逾期。
 * @param amount 扣除售后调减的应收净额。
 */
public record OpenReceivable(long id, String orderNo, BigDecimal unpaid, LocalDate dueDate, boolean open,
                             String clubCode, BigDecimal originalAmount, BigDecimal amount) {}
