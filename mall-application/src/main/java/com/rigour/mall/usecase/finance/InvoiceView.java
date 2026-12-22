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
 * @param applicant 个人取会员昵称，俱乐部取名称，缺失时显示对应业务编号。供应商进项依次取简称、全称、已登记的抬头、供应商编号。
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
 * @param orderNos 商户每张发票仅关联一个销售订单。供应商进项不关联销售订单，使用应付单号。
 * @param actions 当前账号允许的操作。
 * @param files 有查看权限时返回的原件历史。
 */
public record InvoiceView(
        @Schema(description = "商户取申请编号，供应商账款按应付编号关联。") String requestNo,
        @Schema(description = "商户申请时间或进项登记时间（UTC），待开进项为空。") Instant createdAt,
        @Schema(description = "商户订单或供应商账款。") String businessType,
        @Schema(description = "个人取会员昵称，俱乐部取名称，缺失时显示对应业务编号。供应商进项依次取简称、全称、已登记的抬头、供应商编号。") String applicant,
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
        @Schema(description = "商户每张发票仅关联一个销售订单。供应商进项不关联销售订单，使用应付单号。") List<String> orderNos,
        @Schema(description = "当前账号允许的操作。") List<String> actions,
        @Schema(description = "有查看权限时返回的原件历史。") List<InvoiceFileView> files) {}
