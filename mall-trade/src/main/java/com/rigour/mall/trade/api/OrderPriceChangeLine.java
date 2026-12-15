package com.rigour.mall.trade.api;

import java.math.BigDecimal;

/**
 * 按成交原价分摊的订单行新价格。
 *
 * @param id 订单商品行内部ID。
 * @param amount 行应付金额，人民币元。
 * @param discount 行优惠金额，人民币元。
 */
public record OrderPriceChangeLine(long id, BigDecimal amount, BigDecimal discount) {}
