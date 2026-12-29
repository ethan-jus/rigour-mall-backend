package com.rigour.mall.trade.api;

import java.math.BigDecimal;

/** 负责人核验记录。仅新现金单核验与首版报价一致时提供应付上限，历史或异常记录仍阻止删除。 */
public record OrderPriceApproval(long orderId, BigDecimal cashLimit) {}
