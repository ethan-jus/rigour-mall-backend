-- 账期规则、提醒、合同版本和交易时间线分组维护。仅补展示字典，历史订单和合同不重算。
START TRANSACTION;

INSERT INTO sys_dict_type (id, dict_code, dict_name, enabled, remark) VALUES
    (156, 'trade_credit_rule_type', '账期规则类型', 1, '规则编码对应既有品类分组，名称调整不改变适用品类'),
    (157, 'trade_credit_reminder', '账期提醒时间', 1, '编码为到期前提醒天数，0 表示不提醒'),
    (158, 'trade_contract_template_status', '合同模板版本状态', 1, '模板版本状态与订单签约状态分别维护'),
    (159, 'trade_credit_due_status', '账期到期提示', 1, '按结清情况、到期日计算，命中自定义预警档位时使用档位名称'),
    (160, 'trade_order_event', '订单时间线事件', 1, '仅用于订单详情时间线，不增加履约状态或支付状态');

INSERT INTO sys_dict_item (id, dict_type_id, dict_code, item_code, item_label, sort_order, enabled) VALUES
    (15601, 156, 'trade_credit_rule_type', 'A', '台呢 / 鹰眼设备', 10, 1),
    (15602, 156, 'trade_credit_rule_type', 'B', '快消品（方便面 / 水）', 20, 1),
    (15701, 157, 'trade_credit_reminder', '0', '不提醒', 10, 1),
    (15702, 157, 'trade_credit_reminder', '3', '到期前 3 天提醒', 20, 1),
    (15703, 157, 'trade_credit_reminder', '7', '到期前 7 天提醒', 30, 1),
    (15801, 158, 'trade_contract_template_status', 'DRAFT', '已确认 · 待生效', 10, 1),
    (15802, 158, 'trade_contract_template_status', 'ACTIVE', '生效中', 20, 1),
    (15803, 158, 'trade_contract_template_status', 'RETIRED', '已停用', 30, 1),
    (15901, 159, 'trade_credit_due_status', 'OVERDUE', '已逾期', 10, 1),
    (15902, 159, 'trade_credit_due_status', 'NOT_DUE', '未到期', 20, 1),
    (15903, 159, 'trade_credit_due_status', 'SETTLED', '已结清', 30, 1),
    (16001, 160, 'trade_order_event', 'PLACED', '已下单', 10, 1),
    (16002, 160, 'trade_order_event', 'PENDING_AUTHORIZATION', '待账期授权', 20, 1),
    (16003, 160, 'trade_order_event', 'CASH_RECEIVED', '现金已到账', 30, 1),
    (16004, 160, 'trade_order_event', 'CONTRACT_SIGNED', '合同已签署', 40, 1),
    (16005, 160, 'trade_order_event', 'RECEIVED', '客户已签收', 50, 1),
    (16006, 160, 'trade_order_event', 'INVOICE_REQUESTED', '已申请开票', 60, 1),
    (16007, 160, 'trade_order_event', 'CLOSED', '已关闭', 70, 1);
COMMIT;
