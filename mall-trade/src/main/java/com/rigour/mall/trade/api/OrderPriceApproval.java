package com.rigour.mall.trade.api;

import java.math.BigDecimal;

/** 下单首价或历史核验记录。仅与首版报价一致时提供现金上限，历史或异常记录仍阻止删除。 */
public record OrderPriceApproval(long orderId, BigDecimal cashLimit) {}
