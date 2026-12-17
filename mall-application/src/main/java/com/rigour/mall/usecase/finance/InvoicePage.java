package com.rigour.mall.usecase.finance;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * 开票列表及筛选后统计。
 *
 * @param items 本页记录。
 * @param total 总记录数。
 * @param page 页码。
 * @param size 每页条数。
 * @param stats 业务分类计数不受业务类型选择影响，金额和税率按当前筛选统计。
 */
public record InvoicePage(
        @Schema(description = "本页记录。") List<InvoiceView> items,
        @Schema(description = "总记录数。") long total,
        @Schema(description = "页码。") int page,
        @Schema(description = "每页条数。") int size,
        @Schema(description = "业务分类计数不受业务类型选择影响，金额和税率按当前筛选统计。") InvoiceStats stats) {}
