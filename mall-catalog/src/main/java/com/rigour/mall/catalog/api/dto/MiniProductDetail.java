package com.rigour.mall.catalog.api.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * 小程序公开商品详情及售卖规格。
 *
 * @param saleProductNo 该小程序渠道货架的业务编号。
 * @param productCode 关联的商品主档业务编码。
 * @param name 商品主档维护并展示给买家的名称。
 * @param categoryCode 商品归属品类的业务编码。
 * @param categoryName 商品归属品类的展示名称。
 * @param priceFrom 当前公开规格每个售卖单位的标价，单位为人民币元。
 * @param description 运营在货架上维护的商品描述。
 * @param images 该货架的有效图片，按展示顺序返回，无有效图片时为空列表。
 * @param offers 该货架当前公开的售卖规格，当前设计每个在售 SKU 对应一个规格。
 * @param buyable 当前货架及主档是否通过公开可购检查。停用或停售商品无公开详情。
 * @param purchase 由小程序查询用例补充的库存、起订量、总部直发标志与公开现金参考价。
 */
public record MiniProductDetail(
        String saleProductNo, String productCode, String name, String categoryCode, String categoryName,
        BigDecimal priceFrom, String description, List<Image> images, List<Offer> offers, boolean buyable, MiniPurchase purchase) {}
