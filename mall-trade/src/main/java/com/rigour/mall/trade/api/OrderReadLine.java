package com.rigour.mall.trade.api;

import java.math.BigDecimal;

/**
 * 销售行或赠品行的订单成交记录。
 *
 * @param orderId 订单内部 ID。
 * @param id 销售或赠品快照的内部编号。
 * @param productId 成交商品 SPU ID，赠品可为空。
 * @param skuId 成交 SKU ID。
 * @param productName 成交名称快照。
 * @param skuSpec 成交规格快照。
 * @param quantity 订购的基础件数。
 * @param shippedQty 已发基础件数。
 * @param acceptedQty 有效签收件数。
 * @param unitPrice 成交单价，人民币元。
 * @param subtotal 成交行应付小计，人民币元。
 * @param productCode 成交商品编码，历史单或赠品可为空。
 * @param skuCode 成交规格编码，无快照时回读目录。
 * @param coverFileKey 成交首图对象键。
 * @param lineDiscountAmount 本行成交优惠金额（元）。
 * @param itemKind SALE 销售品或 GIFT 赠品。
 */
public record OrderReadLine(
        long orderId,
        long id,
        Long productId,
        long skuId,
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
        BigDecimal lineDiscountAmount) {}
