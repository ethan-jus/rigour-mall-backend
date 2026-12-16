package com.rigour.mall.catalog.api.dto;

import java.math.BigDecimal;

/**
 * 商品详情按单款购买数量试算的买赠进度。实际订单按整单门槛选择一份赠品。
 * @param selectionId 活动业务编号，供预结算选择
 * @param ruleName 活动名称
 * @param eligible 当前数量和折前金额是否同时满足规则
 * @param giftSkuCode 赠品规格业务编码
 * @param giftName 赠品名称
 * @param giftQuantity 赠品数量
 * @param giftUnit 赠品计量单位展示名
 * @param remainingAmount 尚差的折前商品总额，单位为人民币元，无金额门槛时为空
 * @param remainingQty 按活动计量单位尚差的数量，无数量门槛时为空
 * @param unitName 活动门槛的计量单位展示名，无数量门槛时为空
 */
public record MiniGiftProgress(String selectionId, String ruleName, boolean eligible, String giftSkuCode,
                               String giftName, int giftQuantity, String giftUnit, BigDecimal remainingAmount,
                               Integer remainingQty, String unitName) {}
