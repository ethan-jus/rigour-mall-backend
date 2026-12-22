package com.rigour.mall.usecase.finance;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** 本人待申请的已完成订单，库存、退款及占用变化后以提交时的加锁结果为准。 */
public record MiniInvoiceCandidate(
        @Schema(description = "订单编号。") String orderNo,
        @Schema(description = "下单时的采购主体，个人订单为空。每次申请只可选择一个订单。") String clubCode,
        @Schema(description = "下单时间（UTC）。") Instant createdAt,
        @Schema(description = "全部实购及赠品签收后最后一笔实签时间（UTC）。含赠品时须全部凭据齐全才进入候选。无赠品的历史订单缺回执时为空。") Instant acceptedAt,
        @Schema(description = "订单应付额（元），不可替代可开净额。") BigDecimal payableAmount,
        @Schema(description = "已核实实收扣除成功退款及有效占用后的可开净额（元）。") BigDecimal availableAmount,
        @Schema(description = "订单成交商品快照，含赠品。") List<MiniInvoiceDetail.Product> products) {}
