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
 * @param open 是否仍可登记收款。
 */
public record OpenReceivable(long id, String orderNo, BigDecimal unpaid, LocalDate dueDate, boolean open) {}
