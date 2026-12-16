package com.rigour.mall.usecase.catalog;

/**
 * 公开货架只读投影。仓库台账按基础单位计数，前台按当前售卖单位展示。
 * @param saleProductNo 在售商品编号
 * @param stockQuantity 启用仓合计可售单位数，未建账时为空
 * @param stockWarning 可售基础数量是否达到或低于已配置的安全库存
 * @param minimumPieces SKU 起订量折算的基础件数
 * @param casePackQty 货架展示用每箱基础件数
 * @param categoryCode 商品直接所属品类
 * @param parentCategoryCode 上级品类，无上级为空
 * @param rootCategoryCode 三级品类的祖级品类，无祖级为空
 */
record MiniListingStock(String saleProductNo, Long stockQuantity, boolean stockWarning,
                        long minimumPieces, int casePackQty, String categoryCode, String parentCategoryCode,
                        String rootCategoryCode) {}
