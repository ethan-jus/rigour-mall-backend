package com.rigour.mall.finance.internal.invoice;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 已登记的销项蓝字发票。
 *
 * @param id 内部主键。
 * @param requestNo 申请号。
 * @param invoiceNo 发票编号。
 * @param amount 票面金额。
 * @param issuedAt 开具时间（UTC）。
 * @param createdBy 登记人。
 * @param updatedBy 最后经办人。
 */
@TableName("finance_invoice_document")
public record InvoiceDocumentRow(
        @TableId(type = IdType.INPUT) Long id,
        String requestNo,
        String invoiceNo,
        BigDecimal amount,
        LocalDateTime issuedAt,
        long createdBy,
        long updatedBy) {}
