package com.rigour.mall.trade.api;

/**
 * 订单创建时冻结的赠品及买赠规则。
 *
 * @param ruleId 原基线关联的买赠规则主键。
 * @param skuId 原基线关联的赠品 SKU 主键。
 * @param ruleNo 当时生效的买赠规则业务编号。
 * @param skuCode 赠品 SKU 业务编码。
 * @param productName 当时的赠品名称。
 * @param quantity 应配送的赠品基础件数。
 * @param defaultWarehouseCode 按成交时品类与收货城市确定的默认发货仓编码，等待总部仓分配或历史未分仓时为空。
 * @param productCode 赠品商品业务编号。
 * @param skuSpec 赠品规格快照。
 * @param saleUnit 赠送的计量模式，SINGLE 单个或 CASE 整箱。
 * @param saleQuantity 按赠送单位计算的赠送数量。
 * @param packQuantity 每赠送单位对应的基础件数。
 * @param baseUnit 成交时商品基础单位。
 * @param categoryName 成交时商品品类名称。
 * @param supplierName 成交时的供应商名称，缺失时保持空值。
 * @param promotionSnapshot 结算使用的活动规则及单位箱规快照。
 */
public record OrderSubmissionGift(long ruleId, long skuId, String ruleNo, String skuCode, String productName, int quantity, String defaultWarehouseCode,
        String productCode, String skuSpec, String saleUnit, int saleQuantity, int packQuantity,
        String baseUnit, String categoryName, String supplierName, String promotionSnapshot) {}
