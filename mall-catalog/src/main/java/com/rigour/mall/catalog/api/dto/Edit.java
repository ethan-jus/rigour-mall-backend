package com.rigour.mall.catalog.api.dto;

import com.rigour.mall.catalog.api.enums.ListingStatus;
import com.rigour.mall.catalog.api.enums.SaleUnitMode;
import java.util.List;

/**
 * 新增或调整货架时传给商品域的资料。
 *
 * @param productCode 商品主档编码，新增必填，换规格时与目标 SKU 一并提交，普通编辑可省略。
 * @param skuCode 商品 SKU 编码，须归属所选主档。新增或换规格必填，普通编辑可省略。
 * @param saleUnitMode 销售单位方式，按单个或整箱销售。
 * @param boxQty 一个售卖单位包含的基础件数。按单个销售时为 1。
 * @param casePackQty 货架展示的整箱基础件数，可省略。整箱销售时须与 boxQty 一致。
 * @param status 新增时为初始货架状态，空值按待发布处理。编辑时可省略或沿用当前状态。
 * @param description 面向买家的商品描述，货架公开后随详情返回。
 * @param imageFileKeys 按展示顺序排列的 1 至 10 个不同的图片对象键，第一张作为封面。
 */
public record Edit(
        String productCode, String skuCode, SaleUnitMode saleUnitMode, int boxQty, Integer casePackQty, ListingStatus status,
        String description, List<String> imageFileKeys) {}
