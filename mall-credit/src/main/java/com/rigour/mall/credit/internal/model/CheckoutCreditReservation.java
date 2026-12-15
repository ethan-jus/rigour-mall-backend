package com.rigour.mall.credit.internal.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;

/**
 * 一笔销售单对俱乐部额度账户的预占记录。
 *
 * @param id 本次额度预占主键。
 * @param accountId 俱乐部额度账户内部 ID。
 * @param orderId 唯一关联本次交付的销售订单 ID。
 * @param orderNo 本次预占关联的销售订单业务编号。
 * @param reservedAmount 该订单的预占金额，人民币元。
 */
@TableName("credit_reservation")
public record CheckoutCreditReservation(@TableId(type = IdType.INPUT) Long id, long accountId, long orderId,
                                        String orderNo, BigDecimal reservedAmount) {}
