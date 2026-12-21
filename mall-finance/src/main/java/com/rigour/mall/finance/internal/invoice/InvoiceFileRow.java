package com.rigour.mall.finance.internal.invoice;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/**
 * 原件历史记录。
 *
 * @param id 内部主键。
 * @param invoiceNo 发票编号。
 * @param versionNo 版本号。
 * @param fileName 原文件名。
 * @param printedNo 该版票面号码，未登记为空。
 * @param issuedAt 该版开具时间（UTC），未登记为空。
 * @param fileRef 私桶 JSON 文件引用。
 * @param fileSize 本版字节数，历史未记录时为空。
 * @param isCurrent 是否当前下载版本。
 * @param createdBy 上传人。
 * @param updatedBy 最后经办人。
 */
@TableName("finance_invoice_file_version")
public record InvoiceFileRow(
        @TableId(type = IdType.INPUT) Long id,
        String invoiceNo,
        int versionNo,
        String fileName,
        String printedNo,
        LocalDateTime issuedAt,
        String fileRef,
        Integer fileSize,
        int isCurrent,
        long createdBy,
        long updatedBy) {}
