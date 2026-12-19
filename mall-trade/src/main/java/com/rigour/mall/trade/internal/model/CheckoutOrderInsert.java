package com.rigour.mall.trade.internal.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.SalesOrderNumber;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 销售订单主表的新增持久化实体。
 *
 * @param id 正雪花主键。
 * @param orderNo 对外销售订单号。
 * @param orderType 下单主体类型，个人或俱乐部。
 * @param payMode 本单冻结的结算方式。
 * @param userNo 下单会员业务编号，关联会员主档。
 * @param clubCode 采购俱乐部业务编号，个人单为空。
 * @param salesOwnerId 可核验的销售归属员工 ID。
 * @param policyVersion 下单冻结的交易策略业务版本号，基线缺省时为空。
 * @param currentPriceVersionNo 本订单当前报价业务版本号，从 1 开始。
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
 * @param createdAt 下单时间，UTC。
 */
@TableName("trade_order")
public record CheckoutOrderInsert(
        @TableId(type = IdType.INPUT) Long id,
        String orderNo, String orderType,
        OrderSettlementMode payMode, String userNo, String clubCode, Long salesOwnerId,
        String policyVersion, int currentPriceVersionNo, BigDecimal goodsAmount, BigDecimal discountAmount, BigDecimal freightAmount,
        BigDecimal payableAmount, String creditTermCode, Integer creditTermDays, String status, String buyerRemark, String buyerPhoneSnapshot,
        LocalDateTime payExpireAt, LocalDateTime createdAt) {
    public CheckoutOrderInsert {
        if (id == null || !SalesOrderNumber.fromId(id).equals(orderNo)) {
            throw new IllegalArgumentException("销售订单编号必须为 DD 加本单正数主键");
        }
    }
}
