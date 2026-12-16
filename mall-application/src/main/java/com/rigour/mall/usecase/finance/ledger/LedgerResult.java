package com.rigour.mall.usecase.finance.ledger;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 收付款登记或补传回执。
 *
 * @param confirmedCount 本次成功处理的账款笔数。
 */
public record LedgerResult(
        @Schema(description = "本次成功处理的账款笔数。") int confirmedCount) {}
