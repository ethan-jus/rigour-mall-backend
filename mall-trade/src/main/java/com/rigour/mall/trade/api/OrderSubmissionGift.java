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
 */
public record OrderSubmissionGift(long ruleId, long skuId, String ruleNo, String skuCode, String productName, int quantity, String defaultWarehouseCode) {}
