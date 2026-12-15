package com.rigour.mall.supply.api;

/**
 * 关联供应商展示名。
 *
 * @param id 供应商内部 ID。
 * @param supplierCode 供应商主档业务编号。
 * @param name 供应商当前档案名。
 */
public record OrderSupplierLabel(
        long id,
        String supplierCode,
        String name) {}
