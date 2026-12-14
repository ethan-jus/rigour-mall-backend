package com.rigour.mall.catalog.internal.model;

/**
 * 支持一个货架在编号迁移前后的稳定访问与幂等重试。
 *
 * @param saleProductNo 当前公开的正式货架编号。
 * @param legacySaleProductNo 首次编号迁移之前使用的旧号，可能为空。
 * @param previousSaleProductNo 切换到无尾号毫秒编码之前使用的旧号，可能为空。
 */
public record ListingNumberAliases(
        String saleProductNo, String legacySaleProductNo, String previousSaleProductNo) {}
