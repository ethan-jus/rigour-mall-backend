package com.rigour.mall.trade.internal.model;

import com.rigour.mall.trade.api.OrderSubmissionItem;
import java.math.BigDecimal;

/**
 * 批量写入的订单销售行，对外结算快照与基础件单价分开保存。
 *
 * @param id 正雪花商品行主键。
 * @param snapshot 下单用例核对的不可变成交行。
 * @param coverUrl 成交时的小程序公开封面地址，无封面时为空。
 * @param baseUnitPrice 用于原有订单读取口径的基础件单价，人民币元。
 */
public record CheckoutOrderItemRow(long id, OrderSubmissionItem snapshot, BigDecimal baseUnitPrice, String coverUrl) {}
