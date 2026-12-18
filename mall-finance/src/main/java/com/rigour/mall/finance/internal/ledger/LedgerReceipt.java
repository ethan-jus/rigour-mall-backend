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
 * @param receiptNo 财务收款单号。
 * @param clubCode 俱乐部业务编码，个人单为空。
 * @param payChannel 原始收款渠道。
 * @param bankSerialNo 经核实的交易流水号。
 * @param amount 本次实际到账金额。
 * @param unallocatedAmount 本次未核销余额。
 * @param receivedAt 实际到账时间，UTC。
 * @param createdBy 创建人员工主键，系统自动核销时为空。
 * @param updatedBy 最后登记人员工主键，系统自动核销时为空。
 */
@TableName("finance_receipt")
public record LedgerReceipt(
        @TableId(type = IdType.INPUT) Long id,
        String receiptNo,
        String clubCode,
        String payChannel,
        String bankSerialNo,
        BigDecimal amount,
        BigDecimal unallocatedAmount,
        LocalDateTime receivedAt,
        Long createdBy,
        Long updatedBy) {
    public LedgerReceipt {
        FinanceNumber.RECEIPT.requireBound(id, receiptNo);
    }
}
