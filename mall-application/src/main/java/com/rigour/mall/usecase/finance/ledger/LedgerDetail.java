package com.rigour.mall.usecase.finance.ledger;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * 单笔账款及相应收付款历史。
 *
 * @param account 已授权账款详情。
 * @param history 收付款记录及凭证。
 */
public record LedgerDetail<T>(
        @Schema(description = "已授权账款详情。") T account,
        @Schema(description = "收付款记录及凭证。") List<LedgerEntry> history) {}
