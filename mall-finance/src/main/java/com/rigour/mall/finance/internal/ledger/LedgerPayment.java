package com.rigour.mall.finance.internal.ledger;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.rigour.mall.finance.api.FinanceNumber;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 仅用于新增的财务单据实体。
 *
 * @param id 全局唯一主键。
 * @param paymentNo 供应商付款单号。
 * @param payableNo 应付单号。
 * @param supplierCode 供应商编号。
 * @param amount 本笔付款金额。
 * @param bankSerialNo 真实付款流水号。
 * @param operatorId 财务经办员工主键。
 * @param paidAt 登记付款时间，UTC。
 * @param createdBy 创建人员工主键。
 * @param updatedBy 最后登记人员工主键。
 */
@TableName("finance_supplier_payment")
public record LedgerPayment(
        @TableId(type = IdType.INPUT) Long id,
        String paymentNo,
        String payableNo,
        String supplierCode,
        BigDecimal amount,
        String bankSerialNo,
        long operatorId,
        LocalDateTime paidAt,
        long createdBy,
        long updatedBy) {
    public LedgerPayment {
        FinanceNumber.SUPPLIER_PAYMENT.requireBound(id, paymentNo);
    }
}
