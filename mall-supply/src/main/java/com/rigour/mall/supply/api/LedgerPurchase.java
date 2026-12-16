package com.rigour.mall.supply.api;

/**
 * 已验收采购的货品快照。
 *
 * @param receiptNo 采购验收单号。
 * @param supplierCode 发货供应商编号。
 * @param productName 备货明细商品名称。
 * @param quantity 本次验收合格数。
 */
public record LedgerPurchase(
        String receiptNo,
        String supplierCode,
        String productName,
        int quantity) {}
