package com.rigour.mall.contract.internal.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 创建账期订单时写入的待签约合同。
 *
 * @param id 待签约合同记录的正雪花主键。
 * @param contractNo 可公开引用的合同业务编号。
 * @param orderNo 关联的销售订单业务编号。
 * @param clubCode 采购俱乐部业务编号。
 * @param templateCode 订单签约模板业务编码。
 * @param templateVersionNo 成交时锁定的模板业务版本号。
 * @param contractAmount 合同冻结的应付金额，人民币元。
 * @param creditDays 合同冻结的账期自然日数。
 * @param dueDate 下单日起算的到期日期。
 * @param status 初始待签状态。
 */
@TableName("contract_order_agreement")
public record PendingCheckoutAgreement(
        @TableId(type = IdType.INPUT) Long id,
        String contractNo, String orderNo, String clubCode,
        String templateCode, int templateVersionNo, BigDecimal contractAmount,
        int creditDays, LocalDate dueDate, String status) {}
