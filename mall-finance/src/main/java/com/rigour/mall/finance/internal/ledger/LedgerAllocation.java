package com.rigour.mall.finance.internal.ledger;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;

/**
 * 仅用于新增的财务单据实体。
 *
 * @param id 全局唯一主键。
 * @param receiptNo 收款单号。
 * @param receivableNo 应收单号。
 * @param allocatedAmount 本次核销金额。
 * @param createdBy 创建人员工主键，系统自动核销时为空。
 * @param updatedBy 最后登记人员工主键，系统自动核销时为空。
 */
@TableName("finance_receipt_allocation")
public record LedgerAllocation(
        @TableId(type = IdType.INPUT) Long id,
        String receiptNo,
        String receivableNo,
        BigDecimal allocatedAmount,
        Long createdBy,
        Long updatedBy) {}
