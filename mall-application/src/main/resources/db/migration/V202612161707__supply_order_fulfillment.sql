-- 在 DDL 前阻止权限漂移或误继承历史授权。
SET @fulfillment_permission_guard = (
    SELECT 1 UNION ALL
    SELECT 2 WHERE NOT EXISTS (
        SELECT 1 FROM iam_permission
        WHERE id = 1010 AND code = 'warehouseDetail' AND scope_kind = 'ASSIGNED' AND deleted = 0
    ) OR EXISTS (
        SELECT 1 FROM iam_permission WHERE id = 2117 OR code = 'warehouseDetail.ship'
    ) OR EXISTS (
        SELECT 1 FROM iam_role_grant WHERE permission_id = 2117
    )
);

-- 旧任务没有可信的成交行和批次分配，保留原查询，不推断其库存或发货状态。
CREATE TABLE supply_fulfillment_request (
    id BIGINT UNSIGNED NOT NULL COMMENT '履约请求主键',
    action_code VARCHAR(16) NOT NULL COMMENT '履约动作 CREATE 接单、CANCEL 撤销、SHIP 客户出库、ACCEPT 客户签收',
    request_key VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '区分大小写的请求键',
    business_no VARCHAR(32) NOT NULL COMMENT '接单和撤销用订单号，出库用任务号，签收用配送批次号',
    request_hash CHAR(64) NOT NULL COMMENT '规范化请求内容的 SHA-256 摘要',
    result_json JSON NULL COMMENT '首次成功响应，和业务变更同时提交',
    version BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '并发版本',
    created_by BIGINT UNSIGNED NULL COMMENT '创建人员工 ID，交易侧发起接单或撤销时为空',
    updated_by BIGINT UNSIGNED NULL COMMENT '更新人员工 ID',
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间 UTC',
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间 UTC',
    deleted TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标记',
    PRIMARY KEY (id),
    UNIQUE KEY uk_fulfill_request_key (action_code, request_key),
    UNIQUE KEY uk_fulfill_request_business (action_code, business_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='订单履约幂等请求与首次结果';

CREATE TABLE supply_fulfillment_line (
    id BIGINT UNSIGNED NOT NULL COMMENT '履约行主键',
    task_id BIGINT UNSIGNED NOT NULL COMMENT '逻辑关联 supply_fulfillment_task.id',
    item_kind VARCHAR(8) NOT NULL COMMENT '实购 SALE 或赠品 GIFT',
    source_line_id BIGINT UNSIGNED NOT NULL COMMENT '按行类型逻辑关联 trade_order_item.id 或 trade_order_gift.id',
    sku_id BIGINT UNSIGNED NOT NULL COMMENT '逻辑关联库存的规格 ID',
    sku_code VARCHAR(64) NOT NULL COMMENT '成交规格编码',
    product_name VARCHAR(160) NOT NULL COMMENT '接单时商品名称',
    quantity INT NOT NULL COMMENT '应发基础件数',
    reserved_qty INT NOT NULL DEFAULT 0 COMMENT '已预占未发件数',
    shipped_qty INT NOT NULL DEFAULT 0 COMMENT '累计客户实发件数',
    urgent_plan_id BIGINT UNSIGNED NULL COMMENT '缺口加急备货，逻辑关联 supply_stock_plan.id',
    version BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '并发版本',
    created_by BIGINT UNSIGNED NULL COMMENT '创建人员工 ID，自动接单为空',
    updated_by BIGINT UNSIGNED NULL COMMENT '更新人员工 ID',
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间 UTC',
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间 UTC',
    deleted TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标记',
    PRIMARY KEY (id),
    UNIQUE KEY uk_fulfill_source (task_id, item_kind, source_line_id),
    UNIQUE KEY uk_fulfill_urgent (urgent_plan_id),
    KEY idx_fulfill_sku (sku_id, task_id),
    CONSTRAINT ck_fulfill_quantity CHECK (
        quantity > 0 AND reserved_qty >= 0 AND shipped_qty >= 0 AND reserved_qty + shipped_qty <= quantity
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='分仓履约实购和赠品来源行';

ALTER TABLE supply_stock_plan
    MODIFY applicant_id BIGINT UNSIGNED NULL COMMENT '申请人员工 ID，订单自动提报为空';

ALTER TABLE supply_inventory_ledger
    ADD fulfillment_line_id BIGINT UNSIGNED NULL COMMENT '预占、实扣及释放流水逻辑关联 supply_fulfillment_line.id',
    ADD KEY idx_ledger_fulfillment (fulfillment_line_id, biz_type);

ALTER TABLE supply_shipment
    ADD carrier_name VARCHAR(100) NULL COMMENT '出库时承运商名称快照';

ALTER TABLE supply_shipment_item
    ADD order_gift_id BIGINT UNSIGNED NULL COMMENT '赠品来源行，逻辑关联 trade_order_gift.id',
    ADD KEY idx_shipment_item_gift (order_gift_id);

-- 只登记操作，不扩展现有角色的授权范围。
INSERT INTO iam_permission (id, code, name, parent_id, scope_kind, sort_order)
VALUES (2117, 'warehouseDetail.ship', '客户订单出库', 1010, 'ASSIGNED', 70);
