package com.rigour.mall.trade.internal.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.rigour.mall.trade.api.OrderSettlementMode;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 销售订单主表的新增持久化实体。
 *
 * @param id 正雪花主键。
 * @param orderNo 对外销售订单号。
 * @param idempotencyKey 绑定买家的请求键摘要。
 * @param createRequestHash 规范化下单内容摘要。
 * @param checkoutTokenHash 本次成功消费的预结算令牌摘要。
 * @param orderType 下单主体类型，个人或俱乐部。
 * @param payMode 本单冻结的结算方式。
 * @param userId 已鉴权的商城下单用户 ID。
 * @param clubId 俱乐部采购主体 ID，个人单为空。
 * @param salesOwnerId 可核验的销售归属员工 ID。
 * @param policyVersionId 本次采用的交易策略版本，基线缺省时为空。
 * @param currentPriceVersionId 本次创建的第一版报价主键。
 * @param goodsAmount 下单时商品折前合计，人民币元。
 * @param discountAmount 下单时订单总优惠，人民币元。
 * @param freightAmount 下单时运费，人民币元。
 * @param payableAmount 下单时应付金额，人民币元。
 * @param creditTermCode 下单时冻结的账期编码，现金单为空。
 * @param creditTermDays 下单时冻结的账期天数，现金单为空。
 * @param status 现金待付款或账期待签约的初始交易状态。
 * @param buyerRemark 买家下单备注。
 * @param buyerPhoneSnapshot 下单时已核验的买家手机号快照。
 * @param payExpireAt 当前现金订单付款截止时间，UTC。
 * @param createPayExpireAt 建单时的原始付款截止时间，UTC。
 * @param createdAt 下单时间，UTC。
 */
@TableName("trade_order")
public record CheckoutOrderInsert(
        @TableId(type = IdType.INPUT) Long id,
        String orderNo, String idempotencyKey, String createRequestHash, String checkoutTokenHash, String orderType,
        OrderSettlementMode payMode, long userId, Long clubId, Long salesOwnerId, Long policyVersionId,
        long currentPriceVersionId, BigDecimal goodsAmount, BigDecimal discountAmount, BigDecimal freightAmount,
        BigDecimal payableAmount, String creditTermCode, Integer creditTermDays, String status, String buyerRemark, String buyerPhoneSnapshot,
        LocalDateTime payExpireAt, LocalDateTime createPayExpireAt, LocalDateTime createdAt) {}
