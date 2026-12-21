package com.rigour.mall.finance.api.invoice;

import com.rigour.mall.finance.api.InvoiceStatus;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 本人申请及当前有效蓝票的财务投影，仅供服务端组装响应。
 *
 * @param id 仅用于批量查询游标的申请主键。
 * @param requestNo 申请编号。
 * @param clubCode 下单俱乐部编号，个人单为空。
 * @param createdAt 申请时间（UTC）。
 * @param title 开票抬头。
 * @param invoiceType 票种编码。
 * @param taxNo 纳税人识别号，仅单查读取。
 * @param receiveEmail 接收邮箱，仅单查读取。
 * @param totalAmount 申请金额（元）。
 * @param status 有效申请的开票状态。
 * @param printedNo 线下票面号码，未登记为空。
 * @param issuedAt 票面开具时间（UTC），未登记为空。
 * @param registeredAt 财务登记蓝票时间（UTC），与票面日期独立。
 * @param fileName 当前原件文件名，尚无原件时为空。
 * @param uploadedAt 当前原件上传时间（UTC）。
 * @param fileSize 当前原件的字节数，历史未登记时为空。
 * @param fileRef 当前原件的私桶引用，仅单查读取，禁止透传、记录或缓存。
 */
public record MiniInvoiceRecord(
        long id, String requestNo, String clubCode, LocalDateTime createdAt, String title, String invoiceType,
        String taxNo, String receiveEmail, BigDecimal totalAmount, InvoiceStatus status,
        String printedNo, LocalDateTime issuedAt, LocalDateTime registeredAt, String fileName,
        LocalDateTime uploadedAt, String fileRef, Integer fileSize) {}
