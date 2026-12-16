package com.rigour.mall.finance.internal.invoice;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * 发票申请操作记录。
 *
 * @param id 内部主键。
 * @param requestNo 申请号。
 * @param eventType 申请或财务操作。
 * @param operatorId 经办员工，用户申请时为空。
 * @param remark 操作说明。
 * @param createdBy 操作人。
 * @param updatedBy 最后经办人。
 */
@TableName("finance_invoice_request_event")
public record InvoiceEventRow(
        @TableId(type = IdType.INPUT) Long id,
        String requestNo,
        String eventType,
        Long operatorId,
        String remark,
        long createdBy,
        long updatedBy) {}
