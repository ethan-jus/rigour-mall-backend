package com.rigour.mall.trade.api;

/**
 * 购物车持久化的购买意向。以基础件计量，与下单扣减口径一致，不保存价格。
 * @param id 购物车行主键，明细无业务编号
 * @param offerId 在售编号
 * @param skuCode 商品规格编码
 * @param baseQuantity 购买的基础件数
 * @param selected 是否已勾选参与结算
 * @param version 行版本，修改时传入原始值
 */
public record CartLine(long id, String offerId, String skuCode, int baseQuantity, boolean selected, long version) {}
