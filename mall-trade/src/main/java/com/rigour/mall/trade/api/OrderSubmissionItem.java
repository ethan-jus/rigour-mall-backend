package com.rigour.mall.trade.api;

import java.math.BigDecimal;

/**
 * 由服务端预结算确认的成交行数据。
 *
 * @param listingId 原基线在售记录主键。
 * @param spuId 原基线商品主档主键。
 * @param skuId 原基线商品规格主键。
 * @param saleProductNo 购买时的在售商品业务编号。
 * @param productCode 商品主档业务编码。
 * @param skuCode 规格业务编码。
 * @param productName 购买时冻结的商品标题。
 * @param skuSpec 购买时冻结的规格描述。
 * @param saleUnit 下单选择的售卖单位，SINGLE 为单个，CASE 为整箱。
 * @param saleQuantity 本行购买的售卖单位数。
 * @param packQuantity 每个售卖单位包含的基础件数，单个售卖为 1。
 * @param quantity 实际订购基础件数。
 * @param unitPrice 每售卖单位的成交价快照，人民币元。
 * @param lineDiscountAmount 分摊到该行的优惠，人民币元。
 * @param linePayableAmount 行应付小计，人民币元。
 * @param catalogVersion 本次结算核验的在售目录版本。
 * @param coverFileKey 成交时显示的商品封面对象键，无封面时为空。
 * @param defaultWarehouseCode 按成交时品类与收货城市确定的默认发货仓编码，等待总部仓分配或历史未分仓时为空。
 * @param baseUnit 成交时商品基础单位。
 * @param categoryName 成交时商品品类名称。
 * @param supplierName 成交时的供应商名称，缺失时保持空值。
 */
public record OrderSubmissionItem(long listingId, long spuId, long skuId, String saleProductNo, String productCode,
                                  String skuCode, String productName, String skuSpec, String saleUnit, int saleQuantity,
                                  int packQuantity, int quantity, BigDecimal unitPrice, BigDecimal lineDiscountAmount,
                                  BigDecimal linePayableAmount, String catalogVersion, String coverFileKey, String defaultWarehouseCode,
        String baseUnit, String categoryName, String supplierName) {}
