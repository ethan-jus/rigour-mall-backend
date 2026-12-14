-- =============================================================================
-- 增量迁移：仓储档案、覆盖区域、备货快照、线下采购约束放宽、在途流水与调拨差异拆分
-- 依据：2026-12-14 数据库调整清单评审定稿
-- =============================================================================

-- 1. 线下采购边界：放宽发货批次供应商与参考单价为可空，补充实际发货日、凭证照片与幂等键
ALTER TABLE `supply_purchase_delivery`
    MODIFY COLUMN `supplier_id` BIGINT UNSIGNED NULL COMMENT '供应商ID(线下采购允许为空)',
    ADD COLUMN `shipped_on` DATE NULL COMMENT '实际发货日期' AFTER `purchase_file_key`,
    ADD COLUMN `photo_keys_json` JSON NULL COMMENT '发货凭证照片Key列表' AFTER `shipped_on`,
    ADD COLUMN `request_key` VARCHAR(64) NULL COMMENT '发货登记请求幂等键' AFTER `photo_keys_json`,
    ADD UNIQUE KEY `uk_pur_deliv_req_key` (`request_key`);

ALTER TABLE `supply_purchase_delivery_item`
    MODIFY COLUMN `unit_cost` DECIMAL(18,2) NULL COMMENT '采购参考单价(线下采购允许为空)',
    ADD UNIQUE KEY `uk_pur_deliv_plan_item` (`delivery_id`, `plan_item_id`);

-- 2. 仓库档案补齐字段（负责人同时保留展示名与可选员工ID，兼容自由录入与员工绑定）
ALTER TABLE `supply_warehouse`
    ADD COLUMN `owner_name` VARCHAR(80) NULL COMMENT '仓库负责人姓名' AFTER `iam_unit_id`,
    ADD COLUMN `owner_account_id` BIGINT UNSIGNED NULL COMMENT '仓库负责人关联员工ID(逻辑引用iam_account.id,可选)' AFTER `owner_name`,
    ADD COLUMN `contact_phone` VARCHAR(24) NULL COMMENT '仓库联系电话' AFTER `owner_account_id`,
    ADD COLUMN `district_code` VARCHAR(12) NULL COMMENT '区县级区划码' AFTER `city_code`,
    ADD COLUMN `area_m2` DECIMAL(12,2) NULL COMMENT '仓库面积(平方米)' AFTER `detail_address`,
    ADD COLUMN `lease_start` DATE NULL COMMENT '租期开始日期' AFTER `area_m2`,
    ADD COLUMN `lease_end` DATE NULL COMMENT '租期结束日期' AFTER `lease_start`,
    ADD COLUMN `is_full` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否满仓标记(1满仓/0未满)' AFTER `lease_end`,
    ADD COLUMN `coverage_mode` VARCHAR(16) NOT NULL DEFAULT 'CUSTOM' COMMENT '服务覆盖模式(ALL全国/CUSTOM自定义省市)' AFTER `is_full`,
    ADD COLUMN `remark` VARCHAR(500) NULL COMMENT '仓库备注说明' AFTER `coverage_mode`;

-- 3. 仓库覆盖省市明细表 (策略: C)
CREATE TABLE `supply_warehouse_coverage` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `warehouse_id` BIGINT UNSIGNED NOT NULL COMMENT '所属仓库ID',
    `region_code` VARCHAR(12) NOT NULL COMMENT '覆盖省/市国标区划码(逻辑引用sys_region.region_code)',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_wh_cov_region` (`warehouse_id`, `region_code`),
    KEY `idx_wh_cov_region` (`region_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='仓库服务覆盖省市明细';

-- 4. 备货计划主表、明细快照与审批修订号
ALTER TABLE `supply_stock_plan`
    ADD COLUMN `delivery_address` VARCHAR(512) NULL COMMENT '本次备货收货地址快照' AFTER `applicant_id`,
    ADD COLUMN `submitted_at` DATETIME(6) NULL COMMENT '正式提交申请时间(UTC)' AFTER `delivery_address`,
    ADD COLUMN `revision` INT NOT NULL DEFAULT 1 COMMENT '提交修订号(驳回重提递增,区分并发version)' AFTER `submitted_at`;

ALTER TABLE `supply_stock_plan_item`
    ADD COLUMN `product_code` VARCHAR(64) NULL COMMENT '提交时商品/SKU编码快照' AFTER `supplier_id`,
    ADD COLUMN `product_name` VARCHAR(160) NULL COMMENT '提交时商品名称快照' AFTER `product_code`,
    ADD COLUMN `category_name` VARCHAR(128) NULL COMMENT '提交时品类名称快照' AFTER `product_name`,
    ADD COLUMN `unit_mode` VARCHAR(12) NOT NULL DEFAULT 'PIECE' COMMENT '提报单位方式(PIECE件/BOX箱)' AFTER `category_name`,
    ADD COLUMN `input_qty` INT NOT NULL DEFAULT 0 COMMENT '原填提报数量(如2箱存2)' AFTER `unit_mode`,
    ADD COLUMN `pack_qty` INT NOT NULL DEFAULT 1 COMMENT '提交时每箱件数快照' AFTER `input_qty`,
    ADD COLUMN `expected_on` DATE NULL COMMENT '期望到货日期' AFTER `pack_qty`,
    ADD COLUMN `receiving_warehouse_id` BIGINT UNSIGNED NULL COMMENT '本明细实际收货仓ID(支持逐行分仓)' AFTER `expected_on`,
    ADD COLUMN `receiving_address` VARCHAR(512) NULL COMMENT '本明细实际收货地址快照' AFTER `receiving_warehouse_id`;

ALTER TABLE `supply_stock_plan_review`
    ADD COLUMN `revision` INT NOT NULL DEFAULT 1 COMMENT '对应备货计划提交修订号' AFTER `plan_id`,
    ADD UNIQUE KEY `uk_stock_plan_rev_ver` (`plan_id`, `revision`);

-- 5. 到货验收单备注与幂等键
ALTER TABLE `supply_purchase_receipt`
    ADD COLUMN `remark` VARCHAR(500) NULL COMMENT '本次验收说明(含拒收原因)' AFTER `inspected_at`,
    ADD COLUMN `request_key` VARCHAR(64) NULL COMMENT '验收提交请求幂等键' AFTER `remark`,
    ADD UNIQUE KEY `uk_pur_rcpt_req_key` (`request_key`);

-- 6. 库存流水补齐在途与占用结余平衡字段
ALTER TABLE `supply_inventory_ledger`
    ADD COLUMN `delta_in_transit` INT NOT NULL DEFAULT 0 COMMENT '在途库存变动量' AFTER `delta_reserved`,
    ADD COLUMN `after_reserved` INT NOT NULL DEFAULT 0 COMMENT '变动后占用结余' AFTER `after_available`,
    ADD COLUMN `after_in_transit` INT NOT NULL DEFAULT 0 COMMENT '变动后在途结余' AFTER `after_reserved`;

-- 7. 跨仓调拨转出单补实际转出时间与收货快照
ALTER TABLE `supply_transfer_order`
    ADD COLUMN `dispatched_at` DATETIME(6) NULL COMMENT '实际转出时间(UTC)' AFTER `status`,
    ADD COLUMN `receiver_name` VARCHAR(80) NULL COMMENT '转入仓收件人快照' AFTER `dispatched_at`,
    ADD COLUMN `receiver_phone` VARCHAR(24) NULL COMMENT '转入仓联系电话快照' AFTER `receiver_name`,
    ADD COLUMN `receiver_address` VARCHAR(512) NULL COMMENT '转入仓收货地址快照' AFTER `receiver_phone`;

-- 8. 调拨签收单与明细差异精细化拆分
ALTER TABLE `supply_transfer_receipt`
    ADD COLUMN `proof_keys_json` JSON NULL COMMENT '签收实物凭证照片Key列表' AFTER `received_at`,
    ADD COLUMN `request_key` VARCHAR(64) NULL COMMENT '签收提交请求幂等键' AFTER `proof_keys_json`,
    ADD UNIQUE KEY `uk_transfer_rcpt_req_key` (`request_key`);

ALTER TABLE `supply_transfer_receipt_item`
    MODIFY COLUMN `damaged_qty` INT NOT NULL DEFAULT 0 COMMENT '破损件数(仅记录破损)',
    ADD COLUMN `rejected_qty` INT NOT NULL DEFAULT 0 COMMENT '拒收件数' AFTER `damaged_qty`,
    ADD COLUMN `short_qty` INT NOT NULL DEFAULT 0 COMMENT '核准短少件数' AFTER `rejected_qty`,
    ADD COLUMN `exception_type` VARCHAR(32) NULL COMMENT '异常类型(DELAYED/PARTIAL/DAMAGED/REJECTED/SHORT)' AFTER `short_qty`,
    ADD COLUMN `exception_note` VARCHAR(500) NULL COMMENT '异常说明与核对记录' AFTER `exception_type`,
    ADD COLUMN `evidence_keys_json` JSON NULL COMMENT '异常佐证附件Key列表' AFTER `exception_note`,
    ADD COLUMN `resolution` VARCHAR(32) NULL COMMENT '裁定结论(RESHIP/ACCEPT_ACTUAL/RETURN/PENDING)' AFTER `evidence_keys_json`;
