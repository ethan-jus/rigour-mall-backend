package com.rigour.mall.trade.internal.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;

/**
 * 保存销售调价或恢复时新增的独立报价版本。
 *
 * @param id 报价记录主键。
 * @param orderNo 销售订单编号，与报价序号联合定位。
 * @param orderId 关联销售订单。
 * @param versionNo 业务报价序号。
 * @param sourceType 价格来自销售设置或恢复。
 * @param originalAmount 订单商品原额，人民币元。
 * @param discountRate 此次成交倍率。
 * @param adjustedAmount 新报价总应付，人民币元。
 * @param salesRuleCode 成交时销售折扣规则编码，恢复原价时为空。
 * @param salesRuleId 授权的销售折扣规则ID。
 * @param salesRuleName 成交时规则名称快照。
 * @param reason 调整理由。
 * @param operatorId 操作员工ID。
 * @param createdBy 建立报价版本的员工ID。
 */
@TableName("trade_order_price_version")
public record AdminOrderPriceVersion(@TableId(type = IdType.INPUT) Long id, long orderId, String orderNo, int versionNo,
                                     String sourceType, BigDecimal originalAmount, BigDecimal discountRate,
                                     BigDecimal adjustedAmount, Long salesRuleId, String salesRuleCode, String salesRuleName,
                                     String reason, long operatorId, long createdBy) {}
