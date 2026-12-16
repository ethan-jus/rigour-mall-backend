package com.rigour.mall.catalog.api.dto;

import java.math.BigDecimal;

/**
 * 小程序目录列表的一张商品卡片。
 *
 * @param saleProductNo 当前小程序渠道货架的业务编号，用于打开商品详情。
 * @param productCode 关联的商品主档业务编码。
 * @param name 商品主档维护并展示给买家的名称。
 * @param categoryCode 商品归属品类的业务编码。
 * @param categoryName 商品归属品类的展示名称。
 * @param priceFrom 公开默认规格每个售卖单位的标价，单位为人民币元。
 * @param coverImage 用于商品卡片的封面图。无有效图集时为空。
 * @param buyable 当前货架及主档是否通过公开可购检查。现行目录只返回通过检查的商品。
 * @param defaultOffer 商品卡片使用的默认售卖规格及基础件数换算。
 * @param purchase 由小程序查询用例补充的库存、起订量、总部直发标志与公开现金参考价。
 */
public record Product(
        String saleProductNo, String productCode, String name, String categoryCode, String categoryName,
        BigDecimal priceFrom, Image coverImage, boolean buyable, Offer defaultOffer, MiniPurchase purchase) {}
