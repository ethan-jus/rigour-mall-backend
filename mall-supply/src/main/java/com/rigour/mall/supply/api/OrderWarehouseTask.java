package com.rigour.mall.supply.api;

/**
 * 订单履约任务及当前仓库名称。
 *
 * @param orderId 订单内部 ID。
 * @param taskNo 仓配履约任务单号。
 * @param warehouseName 对应仓库当前名称。
 */
public record OrderWarehouseTask(
        long orderId,
        String taskNo,
        String warehouseName) {}
