package com.rigour.mall.web.admin.catalog.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.rigour.mall.catalog.api.dto.SkuOption;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 选品结果，货架选品时附带主档默认供应商。
 *
 * @param sku 现有商品规格、基础价格和默认箱规。
 * @param supplierName 商品主档当前默认供应商名称，未配置或促销场景为空。
 */
public record CatalogSkuOptionResponse(
        @JsonUnwrapped SkuOption sku,
        @Schema(description = "默认供应商当前名称，未配置或促销场景为空", nullable = true) String supplierName) {}
