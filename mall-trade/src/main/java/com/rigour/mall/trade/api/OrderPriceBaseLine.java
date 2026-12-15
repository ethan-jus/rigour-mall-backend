package com.rigour.mall.trade.api;

import java.math.BigDecimal;

/**
 * 历史订单行可核验的折前金额。
 *
 * @param id 订单商品行内部ID。
 * @param grossAmount 成交快照的行折前金额，人民币元。
 */
public record OrderPriceBaseLine(long id, BigDecimal grossAmount) {}
