package com.rigour.mall.trade.api;

import java.math.BigDecimal;

/**
 * 销售行或赠品行的订单成交记录。
 *
 * @param orderId 订单内部 ID。
 * @param id 销售或赠品快照的内部编号。
 * @param productName 成交名称快照。
 * @param skuSpec 成交规格快照。
 * @param quantity 订购的基础件数。
 * @param shippedQty 已发基础件数。
 * @param acceptedQty 有效签收件数。
 * @param unitPrice 成交单价，人民币元。
 * @param subtotal 成交行应付小计，人民币元。
 * @param productCode 成交商品编码，历史赠品可能为空。
 * @param skuCode 成交规格编码。
 * @param coverFileKey 成交首图对象键。
 * @param lineDiscountAmount 本行成交优惠金额（元）。
 * @param itemKind SALE 销售品或 GIFT 赠品。
 * @param saleProductNo 下单时的在售编号，赠品或缺失历史快照为空。
 * @param saleUnit 下单时选择的销售单位。
 * @param saleQuantity 按销售单位选择的数量。
 * @param saleUnitPrice 成交销售单位单价，人民币元。
 * @param defaultWarehouseCode 按成交时品类与收货城市确定的默认发货仓编码，等待总部仓分配或历史未分仓时为空。
 * @param packQty 每个销售或赠送单位对应的基础件数，历史记录可能为空。
 * @param baseUnitSnapshot 成交基础单位。
 * @param categoryNameSnapshot 成交品类名称。
 * @param supplierNameSnapshot 成交时的供应商名称，缺失时为空。
 */
public record OrderReadLine(
        long orderId,
        long id,
        String productName,
        String skuSpec,
        int quantity,
        int shippedQty,
        int acceptedQty,
        BigDecimal unitPrice,
        BigDecimal subtotal,
        String itemKind,
        String productCode,
        String skuCode,
        String coverFileKey,
        BigDecimal lineDiscountAmount, String defaultWarehouseCode,
        String saleProductNo, String saleUnit, Integer saleQuantity, BigDecimal saleUnitPrice,
        Integer packQty, String baseUnitSnapshot, String categoryNameSnapshot, String supplierNameSnapshot) {}
