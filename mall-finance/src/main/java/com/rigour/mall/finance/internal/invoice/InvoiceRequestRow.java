package com.rigour.mall.finance.internal.invoice;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;

/**
 * 销项申请主单。
 *
 * @param id 内部主键。
 * @param requestNo 开票申请号。
 * @param userNo 下单用户编号。
 * @param clubCode 俱乐部编号。
 * @param title 开票抬头。
 * @param taxNo 纳税人识别号。
 * @param receiveEmail 电子票接收邮箱。
 * @param invoiceType 票种编码。
 * @param taxRate 税率编码。
 * @param totalAmount 本次申请金额。
 * @param status 申请状态。
 * @param createdBy 申请会员。
 * @param updatedBy 最后经办人。
 */
@TableName("finance_invoice_request")
public record InvoiceRequestRow(
        @TableId(type = IdType.INPUT) Long id,
        String requestNo,
        String userNo,
        String clubCode,
        String title,
        String taxNo,
        String receiveEmail,
        String invoiceType,
        String taxRate,
        BigDecimal totalAmount,
        String status,
        long createdBy,
        long updatedBy) {}
