package com.rigour.mall.catalog.api;

/**
 * 按成交 SKU 引用可追溯的当前商品资料。
 *
 * @param id SKU 内部 ID。
 * @param skuCode 规格业务编码。
 * @param productCode 当前主档业务编码。
 * @param spec 用于赠品无成交规格快照时的当前规格。
 * @param categoryName 对应的当前品类名称。
 * @param baseUnit 当前主档基础销售单位。
 * @param supplierCode 当前默认供应商业务编号，旧主档未记录时为空。
 * @param supplierId 当前默认供应商 ID，未配置时为空。
 */
public record OrderCatalogReference(
        long id,
        String skuCode,
        String productCode,
        String spec,
        String categoryName,
        String baseUnit,
        String supplierCode,
        Long supplierId) {}
