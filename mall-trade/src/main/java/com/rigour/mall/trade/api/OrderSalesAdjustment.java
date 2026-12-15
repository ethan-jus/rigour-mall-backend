package com.rigour.mall.trade.api;

import java.math.BigDecimal;
import java.util.List;

/**
 * 经过业务校验的新订单报价。
 *
 * @param orderNo 销售订单编号，与报价序号联合定位。
 * @param orderId 当前订单内部ID。
 * @param version 已核验的订单并发版本。
 * @param pricingVersion 新业务价格版本。
 * @param actorId 发起操作的员工ID。
 * @param restore 是否恢复原始报价。
 * @param goodsAmount 订单商品原额，人民币元。
 * @param rate 当前确定的成交倍率。
 * @param payableAmount 新报价总应付，人民币元。
 * @param discountAmount 新报价优惠金额，人民币元。
 * @param ruleCode 成交时销售折扣规则编码，恢复原价时为空。
 * @param ruleId 命中的手动销售规则内部编号，恢复时为空。
 * @param ruleName 命中的销售规则名称快照。
 * @param reason 后台调整说明。
 * @param lines 此价格版本各行应付及优惠分配。
 */
public record OrderSalesAdjustment(long orderId, String orderNo, long version, int pricingVersion, long actorId, boolean restore, BigDecimal goodsAmount,
                                   BigDecimal rate, BigDecimal payableAmount, BigDecimal discountAmount, Long ruleId, String ruleCode,
                                   String ruleName, String reason, List<OrderPriceChangeLine> lines) {}
