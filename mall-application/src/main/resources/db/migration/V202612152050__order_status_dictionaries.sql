-- 后台订单页的四个展示维度。沿用接口业务编码，不改存量订单、支付和履约记录。
-- 类型与字典项在同一事务内新增。主键、类型编码或项编码冲突时直接失败，不覆盖已有配置。
START TRANSACTION;

INSERT INTO sys_dict_type (id, dict_code, dict_name, enabled, remark) VALUES
    (110, 'trade_order_status', '订单状态', 1, '订单履约进度，全部有效商品签收后完成'),
    (111, 'trade_order_pay_mode', '支付方式', 1, '订单选择的现金或账期支付方式'),
    (112, 'trade_order_payment_status', '支付状态', 1, '实际支付结果，账期签约不等于已付款'),
    (113, 'trade_order_item_status', '商品状态', 1, '订单商品行的履约或售后状态');

INSERT INTO sys_dict_item (id, dict_type_id, dict_code, item_code, item_label, sort_order, enabled) VALUES
    (11001, 110, 'trade_order_status', 'PENDING_OUTBOUND', '待出库', 10, 1),
    (11002, 110, 'trade_order_status', 'PARTIAL_OUTBOUND', '部分出库', 20, 1),
    (11003, 110, 'trade_order_status', 'PENDING_SIGN', '待签收', 30, 1),
    (11004, 110, 'trade_order_status', 'COMPLETED', '已完成', 40, 1),
    (11101, 111, 'trade_order_pay_mode', 'CASH', '现金支付', 10, 1),
    (11102, 111, 'trade_order_pay_mode', 'CREDIT', '账期支付', 20, 1),
    (11201, 112, 'trade_order_payment_status', 'UNPAID', '待支付', 10, 1),
    (11202, 112, 'trade_order_payment_status', 'PAID', '已支付', 20, 1),
    (11203, 112, 'trade_order_payment_status', 'CANCELED', '已取消', 30, 1),
    (11301, 113, 'trade_order_item_status', 'PENDING_OUTBOUND', '待出库', 10, 1),
    (11302, 113, 'trade_order_item_status', 'PENDING_SIGN', '待签收', 20, 1),
    (11303, 113, 'trade_order_item_status', 'SIGNED', '已签收', 30, 1),
    (11304, 113, 'trade_order_item_status', 'PENDING_AFTER_SALE', '待售后', 40, 1),
    (11305, 113, 'trade_order_item_status', 'AFTER_SALE_COMPLETED', '已售后', 50, 1);

COMMIT;
