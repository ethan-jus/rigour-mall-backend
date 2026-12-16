package com.rigour.mall.trade.internal.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/**
 * 每个实际客户配送批次追加一条订单状态日志。
 *
 * @param id 状态日志主键
 * @param orderNo 订单编号
 * @param fromStatus 本批出库前的交易流程状态
 * @param toStatus 本批出库后的交易流程状态
 * @param operatorType 操作方类型，STAFF 表示仓库员工
 * @param operatorId 已授权出库员工 ID
 * @param remark 客户配送批次编号及实发数量说明
 * @param occurredAt 实际出库时间（UTC）
 * @param createdBy 登记人即出库员工 ID
 */
@TableName("trade_order_status_log")
public record ShipmentStatusEvent(
        @TableId(type = IdType.INPUT) long id, String orderNo, String fromStatus, String toStatus,
        String operatorType, long operatorId, String remark, LocalDateTime occurredAt, long createdBy) {}
