package com.rigour.mall.usecase.finance;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.List;

/**
 * 发票台账统计。
 *
 * @param orderCount 商户订单开票申请数。
 * @param supplierCount 进项票数。
 * @param totalAmount 总开票金额（元）。
 * @param taxRates 税率分布。
 */
public record InvoiceStats(
        @Schema(description = "商户订单开票申请数。") long orderCount,
        @Schema(description = "进项票数。") long supplierCount,
        @Schema(description = "总开票金额（元）。") BigDecimal totalAmount,
        @Schema(description = "税率分布。") List<TaxRateCount> taxRates) {}
