-- 后台订单改价、软删与规则维护的幂等凭据。已有订单及折扣历史继续沿用原 ID。
CREATE TABLE trade_order_admin_request (
    id BIGINT UNSIGNED NOT NULL COMMENT '后台订单写请求主键',
    actor_id BIGINT UNSIGNED NOT NULL COMMENT '发起操作的后台员工ID',
    action_code VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '动作编码，区分改价、删除及规则管理',
    request_key VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '客户端提交的幂等键',
    request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '规范化请求内容及资源的SHA-256摘要',
    result_json JSON NULL COMMENT '首次成功的最小结果，仅保存编号、版本、状态和金额等非敏感业务资料',
    version BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '幂等凭据写入版本',
    created_by BIGINT UNSIGNED NOT NULL COMMENT '登记请求的员工ID',
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '登记请求的UTC时间',
    updated_by BIGINT UNSIGNED NOT NULL COMMENT '最后更新的员工ID',
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '最后更新的UTC时间',
    deleted TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标记，已完成请求保留供重放',
    PRIMARY KEY (id),
    UNIQUE KEY uk_order_admin_request_actor_action_key (actor_id, action_code, request_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='后台订单业务写入幂等凭据';

ALTER TABLE trade_order_price_version
    ADD COLUMN sales_rule_id BIGINT UNSIGNED NULL COMMENT '改价时命中的销售折扣规则ID，逻辑引用catalog_cash_discount_rule.id',
    ADD COLUMN sales_rule_name VARCHAR(120) NULL COMMENT '改价时所用规则名称快照';

ALTER TABLE catalog_cash_discount_rule
    ADD COLUMN sales_min_rate_bps INT NULL COMMENT '授权销售手动改价的最低倍率基点；留空表示仅用于自动折扣',
    ADD COLUMN sales_max_rate_bps INT NULL COMMENT '授权销售手动改价的最高倍率基点；留空表示仅用于自动折扣';

INSERT INTO iam_permission (id, code, name, parent_id, view_key, scope_kind, sort_order) VALUES
    (2031, 'orders.export', '导出订单', 1014, NULL, 'GLOBAL', 0),
    (2032, 'orders.delete', '删除未成交订单', 1014, NULL, 'GLOBAL', 10),
    (2033, 'orders.priceAdjust', '设置和恢复订单销售折扣', 1014, NULL, 'GLOBAL', 20),
    (2034, 'orders.cashRules', '管理现金折扣周期规则', 1014, NULL, 'GLOBAL', 30);

INSERT INTO iam_role_grant (role_id, permission_id, data_scope)
SELECT role.id, action.id, 'ALL'
FROM iam_role role
JOIN iam_role_grant parent ON parent.role_id = role.id AND parent.permission_id = 1014 AND parent.data_scope = 'ALL'
JOIN iam_permission action ON action.parent_id = 1014 AND action.id IN (2031, 2032, 2033, 2034)
WHERE role.code = 'OPERATIONS';
