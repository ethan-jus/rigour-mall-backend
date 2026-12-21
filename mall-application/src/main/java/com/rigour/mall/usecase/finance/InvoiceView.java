package com.rigour.mall.usecase.finance;

import io.swagger.v3.oas.annotations.media.Schema;
import com.rigour.mall.finance.api.InvoiceStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * 开票列表及详情响应。
 *
 * @param requestNo 商户取申请编号，供应商账款按应付编号关联。
 * @param createdAt 商户申请时间或进项登记时间（UTC），待开进项为空。
 * @param businessType 商户订单或供应商账款。
 * @param applicant 申请人或供应商。
 * @param payableNo 应付单号。
 * @param title 开票抬头。
 * @param taxNo 纳税人识别号。
 * @param receiveEmail 接收邮箱。
 * @param totalAmount 本次开票金额（元）。
 * @param invoiceType 票种字典编码。
 * @param taxRate 税率字典编码。
 * @param status 有效开票状态。
 * @param invoiceNo 线下票面号码，未登记为空。
 * @param issuedAt 票据开具时间（UTC）。
 * @param version 操作版本。
 * @param hasFile 是否有可用原件。
 * @param orderNos 关联订单编号。
 * @param actions 当前账号允许的操作。
 * @param files 有查看权限时返回的原件历史。
 */
public record InvoiceView(
        @Schema(description = "商户取申请编号，供应商账款按应付编号关联。") String requestNo,
        @Schema(description = "商户申请时间或进项登记时间（UTC），待开进项为空。") Instant createdAt,
        @Schema(description = "商户订单或供应商账款。") String businessType,
        @Schema(description = "申请人或供应商。") String applicant,
        @Schema(description = "应付单号。") String payableNo,
        @Schema(description = "开票抬头。") String title,
        @Schema(description = "纳税人识别号。") String taxNo,
        @Schema(description = "接收邮箱。") String receiveEmail,
        @Schema(description = "本次开票金额（元）。") BigDecimal totalAmount,
        @Schema(description = "票种字典编码。") String invoiceType,
        @Schema(description = "税率字典编码。") String taxRate,
        @Schema(description = "有效开票状态。", implementation = String.class, allowableValues = {"PENDING", "ISSUED"}) InvoiceStatus status,
        @Schema(description = "线下票面号码，未登记为空。") String invoiceNo,
        @Schema(description = "票据开具时间（UTC）。") Instant issuedAt,
        @Schema(description = "操作版本。") long version,
        @Schema(description = "是否有可用原件。") boolean hasFile,
        @Schema(description = "商户新申请仅关联一个订单，历史按实际记录返回。供应商使用应付编号。") List<String> orderNos,
        @Schema(description = "当前账号允许的操作。") List<String> actions,
        @Schema(description = "有查看权限时返回的原件历史。") List<InvoiceFileView> files) {}
