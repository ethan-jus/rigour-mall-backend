package com.rigour.mall.usecase.finance.ledger;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * 批量确认入参，一批内禁止重复应收单和重复交易流水。
 *
 * @param items 应收明细，一次 1 至 100 条。
 */
public record ReceivableBatch(
        @Schema(description = "应收明细，一次 1 至 100 条。") List<ReceivableItem> items) {}
