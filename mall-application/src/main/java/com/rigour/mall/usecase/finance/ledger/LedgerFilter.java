package com.rigour.mall.usecase.finance.ledger;

import com.rigour.mall.finance.api.ledger.LedgerStatus;

/**
 * 单次台账筛选条件。
 *
 * @param keyword 订单号、俱乐部名、供应商名称或采购验收编号。
 * @param status 当前状态筛选，空值选择全部。
 * @param payMode 订单支付方式编码。
 * @param settlementMode 供应商结算方式编码。
 * @param invoiceStatus 供应商进项票状态，明确待开 PENDING 或已开 ISSUED。
 * @param page 页码，从 1 开始。
 * @param size 每页 1 至 100 条。
 */
public record LedgerFilter(
        String keyword,
        LedgerStatus status,
        String payMode,
        String settlementMode,
        String invoiceStatus,
        int page,
        int size) {}
