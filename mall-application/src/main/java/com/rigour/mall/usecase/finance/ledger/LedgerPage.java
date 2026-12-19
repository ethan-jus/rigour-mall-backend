package com.rigour.mall.usecase.finance.ledger;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * 按业务条件与状态筛选后的账款台账。
 *
 * @param items 当前页行。
 * @param total 筛选后总条数。
 * @param page 当前页，从 1 开始。
 * @param size 每页条数。
 * @param summary 卡片汇总全部匹配行，页签笔数只忽略收付款状态。
 */
public record LedgerPage<T>(
        @Schema(description = "当前页行。") List<T> items,
        @Schema(description = "筛选后总条数。") long total,
        @Schema(description = "当前页，从 1 开始。") int page,
        @Schema(description = "每页条数。") int size,
        @Schema(description = "卡片汇总全部匹配行，页签笔数只忽略收付款状态。") LedgerSummary summary) {}
