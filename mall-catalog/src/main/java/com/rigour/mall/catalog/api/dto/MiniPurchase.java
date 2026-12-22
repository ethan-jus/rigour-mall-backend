package com.rigour.mall.catalog.api.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * 单款商品的公开现金估价，不含会员身份优惠，不预占库存。成交前必须重新预结算。
 * @param stockQuantity 启用仓合计可用的完整售卖单位数，无库存账时为空
 * @param stockWarning 可用量是否已达到配置的安全库存预警线
 * @param headquartersOnly 是否由当前品类策略指定总部仓直发，缺少有效策略时为空
 * @param unitName 购买数量及单价使用的销售单位字典名称
 * @param casePackQty 每箱的基础单位数量
 * @param minOrderQuantity 将 SKU 门槛按当前售卖方式向上换算的最少购买数量
 * @param quantity 本次估价的售卖单位数，默认按起订量
 * @param cashRate 基础现金折扣倍率，未启用为 1
 * @param cashPrice 每售卖单位的参考现金价，人民币元，四舍五入至分
 * @param originalAmount 折前总额，人民币元
 * @param cashAmount 总额应用现金折扣后四舍五入至分，人民币元
 * @param savedAmount 相对于折前总额的优惠金额，人民币元
 * @param promotions 详情中的赠品门槛进度，列表不加载，返回空数组
 * @param cashEstimateWarning 本次数量的现金估价提示，正常为空，不限制加购或账期
 */
public record MiniPurchase(Long stockQuantity, boolean stockWarning, Boolean headquartersOnly,
                           String unitName, int casePackQty, int minOrderQuantity, int quantity,
                           BigDecimal cashRate, BigDecimal cashPrice, BigDecimal originalAmount,
                           BigDecimal cashAmount, BigDecimal savedAmount, List<MiniGiftProgress> promotions,
                           String cashEstimateWarning) {}
