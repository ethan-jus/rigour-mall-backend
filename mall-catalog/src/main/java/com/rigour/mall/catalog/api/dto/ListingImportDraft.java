package com.rigour.mall.catalog.api.dto;

import com.rigour.mall.catalog.api.enums.ListingStatus;
import com.rigour.mall.catalog.api.enums.SaleUnitMode;
import java.util.List;

/**
 * SKU 定位的单行在售商品导入资料。
 *
 * @param skuCode 商品规格的业务编码，用于关联商品库及已有货架
 * @param saleUnitMode 按单个或整箱销售的配置
 * @param boxQty 一个售卖单位折合的基础件数
 * @param casePackQty 整箱所包含的基础件数。按单个销售时也可用于配置箱规。
 * @param description 货架展示的商品说明
 * @param imageFileKeys 按展示顺序排列的公开图片对象键
 * @param status 新建时的初始状态。更新时须为空或与现有状态一致
 * @param version 覆盖已有货架时用于并发检查的乐观锁版本
 */
public record ListingImportDraft(
        String skuCode, SaleUnitMode saleUnitMode, int boxQty, Integer casePackQty, String description,
        List<String> imageFileKeys, ListingStatus status, Long version) {
    /**
     * 由历史模板的售卖单位换算量构造导入资料，缺少独立整箱件数时沿用货架或商品主档。
     */
    public ListingImportDraft(String skuCode, SaleUnitMode saleUnitMode, int boxQty, String description,
                              List<String> imageFileKeys, ListingStatus status, Long version) {
        this(skuCode, saleUnitMode, boxQty, null, description, imageFileKeys, status, version);
    }
}
