-- 后台订单详情展示仓储实时进度。独立于订单四种履约状态，不写入订单表。
START TRANSACTION;

INSERT INTO sys_dict_type (id, dict_code, dict_name, enabled, remark) VALUES
    (164, 'trade_fulfillment_stage', '订单仓储履约进度', 1, '仓库接单、预占、补货和发货进度，不改变订单或支付状态');

INSERT INTO sys_dict_item (id, dict_type_id, dict_code, item_code, item_label, sort_order, enabled) VALUES
    (16401, 164, 'trade_fulfillment_stage', 'NOT_STARTED', '未接单', 10, 1),
    (16402, 164, 'trade_fulfillment_stage', 'WAITING_STOCK', '等待备货', 20, 1),
    (16403, 164, 'trade_fulfillment_stage', 'READY_TO_SHIP', '待出库', 30, 1),
    (16404, 164, 'trade_fulfillment_stage', 'PARTIAL_SHIPPED', '部分出库', 40, 1),
    (16405, 164, 'trade_fulfillment_stage', 'SHIPPED', '已出库', 50, 1),
    (16406, 164, 'trade_fulfillment_stage', 'CANCELLED', '已撤销', 60, 1);

COMMIT;
