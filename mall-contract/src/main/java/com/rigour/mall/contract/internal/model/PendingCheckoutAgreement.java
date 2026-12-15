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
 * @param orderId 逻辑关联本次建单的内部 ID。
 * @param clubId 采购俱乐部 ID。
 * @param templateVersionId 成交时锁定的模板版本主键。
 * @param contractAmount 合同冻结的应付金额，人民币元。
 * @param creditDays 合同冻结的账期自然日数。
 * @param dueDate 下单日起算的到期日期。
 * @param status 初始待签状态。
 */
@TableName("contract_order_agreement")
public record PendingCheckoutAgreement(
        @TableId(type = IdType.INPUT) Long id,
        String contractNo, long orderId, long clubId, long templateVersionId, BigDecimal contractAmount, int creditDays,
        LocalDate dueDate, String status) {}
