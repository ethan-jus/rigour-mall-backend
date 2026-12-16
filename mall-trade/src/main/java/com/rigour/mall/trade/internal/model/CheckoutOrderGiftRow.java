package com.rigour.mall.trade.internal.model;

import com.rigour.mall.trade.api.OrderSubmissionGift;

/**
 * 批量写入的赠品冻结明细。
 *
 * @param id 正雪花赠品明细主键。
 * @param snapshot 下单用例核对的不可变赠品数据。
 */
public record CheckoutOrderGiftRow(long id, OrderSubmissionGift snapshot) {}
