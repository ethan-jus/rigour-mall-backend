package com.rigour.mall.web.mini.finance;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
/**
 * 同一主体可以申请多单合开。
 *
 * @param orderNos 申请开票的订单编号。
 * @param title 开票抬头。
 * @param taxNo 纳税人识别号。
 * @param receiveEmail 电子票接收邮箱。
 * @param invoiceType 票种编码。
 */
public record InvoiceApplication(
        @Schema(description = "申请开票的订单编号。") List<String> orderNos,
        @Schema(description = "开票抬头。") String title,
        @Schema(description = "纳税人识别号。") String taxNo,
        @Schema(description = "电子票接收邮箱。") String receiveEmail,
        @Schema(description = "票种编码。") String invoiceType) {}
