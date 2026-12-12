-- 模块脚本：06_supply_fulfillment.sql（共 22 张表）

-- 仓库主档(对照IAM仓库单元) (策略: A)
CREATE TABLE `supply_warehouse` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `warehouse_code` VARCHAR(64) NOT NULL COMMENT '仓库编码',
    `name` VARCHAR(80) NOT NULL COMMENT '仓库名称',
    `warehouse_type` VARCHAR(24) NOT NULL DEFAULT 'REGIONAL' COMMENT '类型(HQ总部仓/REGIONAL区域仓)',
    `iam_unit_id` BIGINT UNSIGNED NOT NULL COMMENT '逻辑引用iam_unit.id',
    `province_code` VARCHAR(12) NULL COMMENT '省级区划码',
    `city_code` VARCHAR(12) NULL COMMENT '市级区划码',
    `detail_address` VARCHAR(255) NULL COMMENT '仓库地址',
    `status` VARCHAR(32) NOT NULL DEFAULT 'ENABLED' COMMENT '状态(ENABLED/DISABLED)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_supply_warehouse_warehouse_code` (`warehouse_code`),
    UNIQUE KEY `uk_supply_warehouse_iam_unit_id` (`iam_unit_id`),
    KEY `idx_warehouse_type` (`warehouse_type`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='仓库主档(对照IAM仓库单元)';

-- 承运商/物流公司字典 (策略: B)
CREATE TABLE `supply_carrier` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `carrier_code` VARCHAR(64) NOT NULL COMMENT '承运商标准编码',
    `name` VARCHAR(80) NOT NULL COMMENT '承运商名称',
    `contact_phone` VARCHAR(32) NULL COMMENT '客服电话',
    `enabled` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '启用标记',
    `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标记(1已删/0未删)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_supply_carrier_carrier_code` (`carrier_code`),
    KEY `idx_carrier_enabled` (`deleted`, `enabled`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='承运商/物流公司字典';

-- 仓配履约公共参数版本 (策略: A)
CREATE TABLE `supply_fulfillment_policy` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `policy_version` VARCHAR(32) NOT NULL COMMENT '策略版本号',
    `auto_accept_hours` INT NOT NULL DEFAULT 24 COMMENT '物流签收回传满N小时自动确认签收',
    `hq_only_categories_json` JSON NULL COMMENT '仅限总部仓直发品类编码列表(如台呢/鹰眼)',
    `status` VARCHAR(32) NOT NULL DEFAULT 'ACTIVE' COMMENT '状态(DRAFT/ACTIVE/RETIRED)',
    `effective_at` DATETIME(6) NOT NULL COMMENT '生效时间(UTC)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_supply_fulfillment_policy_policy_version` (`policy_version`),
    KEY `idx_fulfill_policy_status` (`status`, `effective_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='仓配履约公共参数版本';

-- 仓库SKU实时库存余额 (策略: A)
CREATE TABLE `supply_warehouse_inventory` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `warehouse_id` BIGINT UNSIGNED NOT NULL COMMENT '仓库ID',
    `sku_id` BIGINT UNSIGNED NOT NULL COMMENT '逻辑引用catalog_sku.id',
    `available_qty` INT NOT NULL DEFAULT 0 COMMENT '可分配库存件数',
    `reserved_qty` INT NOT NULL DEFAULT 0 COMMENT '已占用待出库件数',
    `in_transit_qty` INT NOT NULL DEFAULT 0 COMMENT '在途调拨/采购件数',
    `safety_stock_qty` INT NOT NULL DEFAULT 0 COMMENT '安全库存预警阈值',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_inv_wh_sku` (`warehouse_id`, `sku_id`),
    KEY `idx_inv_sku` (`sku_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='仓库SKU实时库存余额';

-- 通用库存出入库流水台账(只追加) (策略: A)
CREATE TABLE `supply_inventory_ledger` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `warehouse_id` BIGINT UNSIGNED NOT NULL COMMENT '仓库ID',
    `sku_id` BIGINT UNSIGNED NOT NULL COMMENT '逻辑引用catalog_sku.id',
    `biz_type` VARCHAR(32) NOT NULL COMMENT '业务类型(PURCHASE_IN/MANUAL_IN/TRANSFER_OUT/TRANSFER_IN/ORDER_RESERVE/ORDER_DEDUCT/ORDER_RELEASE/AFTERSALE_IN)',
    `biz_no` VARCHAR(64) NOT NULL COMMENT '关联业务单号',
    `biz_item_id` BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '关联业务明细行ID',
    `delta_available` INT NOT NULL DEFAULT 0 COMMENT '可用库存变动量',
    `delta_reserved` INT NOT NULL DEFAULT 0 COMMENT '占用库存变动量',
    `after_available` INT NOT NULL COMMENT '变动后可用结余',
    `occurred_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '过账时间(UTC)',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_inv_ledger_idem` (`biz_type`, `biz_no`, `biz_item_id`),
    KEY `idx_inv_ledger_wh_sku` (`warehouse_id`, `sku_id`, `occurred_at`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='通用库存出入库流水台账(只追加)';

-- 月度备货计划主表 (策略: B)
CREATE TABLE `supply_stock_plan` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `plan_no` VARCHAR(32) NOT NULL COMMENT '备货计划单号',
    `warehouse_id` BIGINT UNSIGNED NOT NULL COMMENT '目标仓库ID',
    `plan_month` CHAR(7) NOT NULL COMMENT '计划月份(YYYY-MM)',
    `status` VARCHAR(32) NOT NULL DEFAULT 'DRAFT' COMMENT '状态(DRAFT/PENDING_REVIEW/APPROVED/REJECTED/CLOSED)',
    `applicant_id` BIGINT UNSIGNED NOT NULL COMMENT '申请人员工ID',
    `remark` VARCHAR(500) NULL COMMENT '备注',
    `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标记(1已删/0未删)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_supply_stock_plan_plan_no` (`plan_no`),
    KEY `idx_stock_plan_wh` (`warehouse_id`, `status`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='月度备货计划主表';

-- 备货计划商品明细 (策略: C)
CREATE TABLE `supply_stock_plan_item` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `plan_id` BIGINT UNSIGNED NOT NULL COMMENT '备货计划ID',
    `sku_id` BIGINT UNSIGNED NOT NULL COMMENT '逻辑引用catalog_sku.id',
    `supplier_id` BIGINT UNSIGNED NULL COMMENT '拟采购供应商ID',
    `requested_qty` INT NOT NULL COMMENT '申请件数',
    `approved_qty` INT NOT NULL DEFAULT 0 COMMENT '审批通过件数',
    `received_qty` INT NOT NULL DEFAULT 0 COMMENT '累计合格实收件数',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_stock_plan_item_plan` (`plan_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='备货计划商品明细';

-- 备货计划审批记录(只追加) (策略: A)
CREATE TABLE `supply_stock_plan_review` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `plan_id` BIGINT UNSIGNED NOT NULL COMMENT '备货计划ID',
    `reviewer_id` BIGINT UNSIGNED NOT NULL COMMENT '审批人员工ID',
    `decision` VARCHAR(24) NOT NULL COMMENT '审批决定(APPROVED/REJECTED)',
    `comment` VARCHAR(500) NULL COMMENT '审批意见',
    `reviewed_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '审批时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_stock_plan_rev_plan` (`plan_id`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='备货计划审批记录(只追加)';

-- 供应商采购发货批次 (策略: A)
CREATE TABLE `supply_purchase_delivery` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `delivery_no` VARCHAR(32) NOT NULL COMMENT '发货批次单号',
    `plan_id` BIGINT UNSIGNED NOT NULL COMMENT '关联备货计划ID',
    `supplier_id` BIGINT UNSIGNED NOT NULL COMMENT '供应商ID',
    `carrier_id` BIGINT UNSIGNED NULL COMMENT '承运商ID',
    `tracking_no` VARCHAR(64) NULL COMMENT '物流运单号',
    `purchase_file_key` VARCHAR(512) NULL COMMENT '采购发货原件Key',
    `status` VARCHAR(32) NOT NULL DEFAULT 'SHIPPED' COMMENT '状态(SHIPPED/PARTIAL_RECEIVED/RECEIVED)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_supply_purchase_delivery_delivery_no` (`delivery_no`),
    KEY `idx_pur_deliv_plan` (`plan_id`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='供应商采购发货批次';

-- 供应商采购发货明细 (策略: A)
CREATE TABLE `supply_purchase_delivery_item` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `delivery_id` BIGINT UNSIGNED NOT NULL COMMENT '发货批次ID',
    `plan_item_id` BIGINT UNSIGNED NOT NULL COMMENT '备货计划明细ID',
    `sku_id` BIGINT UNSIGNED NOT NULL COMMENT '逻辑引用catalog_sku.id',
    `shipped_qty` INT NOT NULL COMMENT '发货件数',
    `unit_cost` DECIMAL(18,2) NOT NULL COMMENT '采购参考单价',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_pur_deliv_item_deliv` (`delivery_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='供应商采购发货明细';

-- 采购到货验收主单 (策略: A)
CREATE TABLE `supply_purchase_receipt` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `receipt_no` VARCHAR(32) NOT NULL COMMENT '到货验收单号',
    `delivery_id` BIGINT UNSIGNED NOT NULL COMMENT '采购发货批次ID',
    `warehouse_id` BIGINT UNSIGNED NOT NULL COMMENT '收货仓库ID',
    `inspector_id` BIGINT UNSIGNED NOT NULL COMMENT '验收员员工ID',
    `status` VARCHAR(32) NOT NULL DEFAULT 'COMPLETED' COMMENT '状态(COMPLETED)',
    `inspected_at` DATETIME(6) NOT NULL COMMENT '验收时间(UTC)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_supply_purchase_receipt_receipt_no` (`receipt_no`),
    KEY `idx_pur_rcpt_deliv` (`delivery_id`),
    KEY `idx_pur_rcpt_wh` (`warehouse_id`, `inspected_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='采购到货验收主单';

-- 采购到货逐行合格与拒收实收 (策略: A)
CREATE TABLE `supply_purchase_receipt_item` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `receipt_id` BIGINT UNSIGNED NOT NULL COMMENT '到货验收单ID',
    `delivery_item_id` BIGINT UNSIGNED NOT NULL COMMENT '采购发货明细ID',
    `sku_id` BIGINT UNSIGNED NOT NULL COMMENT '逻辑引用catalog_sku.id',
    `qualified_qty` INT NOT NULL DEFAULT 0 COMMENT '合格入库件数',
    `rejected_qty` INT NOT NULL DEFAULT 0 COMMENT '拒收件数',
    `diff_reason` VARCHAR(255) NULL COMMENT '差异原因说明',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_pur_rcpt_item_rcpt` (`receipt_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='采购到货逐行合格与拒收实收';

-- 批量跨仓调拨转出主单 (策略: A)
CREATE TABLE `supply_transfer_order` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `transfer_no` VARCHAR(32) NOT NULL COMMENT '调拨单号',
    `from_warehouse_id` BIGINT UNSIGNED NOT NULL COMMENT '调出仓库ID',
    `to_warehouse_id` BIGINT UNSIGNED NOT NULL COMMENT '调入目标仓库ID',
    `carrier_id` BIGINT UNSIGNED NULL COMMENT '承运商ID',
    `tracking_no` VARCHAR(64) NULL COMMENT '运单号',
    `photo_keys_json` JSON NULL COMMENT '转出凭证照片Key列表',
    `status` VARCHAR(32) NOT NULL DEFAULT 'IN_TRANSIT' COMMENT '状态(IN_TRANSIT/PARTIAL_RECEIVED/RECEIVED)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_supply_transfer_order_transfer_no` (`transfer_no`),
    KEY `idx_transfer_from` (`from_warehouse_id`, `status`),
    KEY `idx_transfer_to` (`to_warehouse_id`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='批量跨仓调拨转出主单';

-- 批量跨仓调拨转出明细 (策略: A)
CREATE TABLE `supply_transfer_order_item` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `transfer_order_id` BIGINT UNSIGNED NOT NULL COMMENT '调拨主单ID',
    `sku_id` BIGINT UNSIGNED NOT NULL COMMENT '逻辑引用catalog_sku.id',
    `shipped_qty` INT NOT NULL COMMENT '转出件数',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_transfer_item_ord` (`transfer_order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='批量跨仓调拨转出明细';

-- 区域仓调拨签收入库单 (策略: A)
CREATE TABLE `supply_transfer_receipt` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `receipt_no` VARCHAR(32) NOT NULL COMMENT '调拨入库单号',
    `transfer_order_id` BIGINT UNSIGNED NOT NULL COMMENT '关联调拨转出单ID',
    `to_warehouse_id` BIGINT UNSIGNED NOT NULL COMMENT '收货仓库ID',
    `receiver_id` BIGINT UNSIGNED NOT NULL COMMENT '签收仓管员工ID',
    `status` VARCHAR(32) NOT NULL DEFAULT 'CONFIRMED' COMMENT '状态(CONFIRMED)',
    `received_at` DATETIME(6) NOT NULL COMMENT '签收入库时间(UTC)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_supply_transfer_receipt_receipt_no` (`receipt_no`),
    KEY `idx_transfer_rcpt_ord` (`transfer_order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='区域仓调拨签收入库单';

-- 调拨签收实收与破损明细 (策略: A)
CREATE TABLE `supply_transfer_receipt_item` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `transfer_receipt_id` BIGINT UNSIGNED NOT NULL COMMENT '调拨入库单ID',
    `transfer_item_id` BIGINT UNSIGNED NOT NULL COMMENT '调拨转出明细ID',
    `sku_id` BIGINT UNSIGNED NOT NULL COMMENT '逻辑引用catalog_sku.id',
    `received_qty` INT NOT NULL DEFAULT 0 COMMENT '合格入库件数',
    `damaged_qty` INT NOT NULL DEFAULT 0 COMMENT '破损/差异件数',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_transfer_rcpt_item_rcpt` (`transfer_receipt_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='调拨签收实收与破损明细';

-- 仓库订单履约出库任务单 (策略: A)
CREATE TABLE `supply_fulfillment_task` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `task_no` VARCHAR(32) NOT NULL COMMENT '履约任务单号',
    `order_id` BIGINT UNSIGNED NOT NULL COMMENT '逻辑引用trade_order.id',
    `warehouse_id` BIGINT UNSIGNED NOT NULL COMMENT '发货仓库ID',
    `status` VARCHAR(32) NOT NULL DEFAULT 'PENDING' COMMENT '状态(PENDING/PARTIAL_SHIPPED/SHIPPED/CANCELLED)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_supply_fulfillment_task_task_no` (`task_no`),
    KEY `idx_fulfill_wh_status` (`warehouse_id`, `status`, `id`),
    KEY `idx_fulfill_order` (`order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='仓库订单履约出库任务单';

-- 订单分批出库配送单 (策略: A)
CREATE TABLE `supply_shipment` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `shipment_no` VARCHAR(32) NOT NULL COMMENT '配送单号',
    `task_id` BIGINT UNSIGNED NOT NULL COMMENT '履约任务ID',
    `order_id` BIGINT UNSIGNED NOT NULL COMMENT '逻辑引用trade_order.id',
    `warehouse_id` BIGINT UNSIGNED NOT NULL COMMENT '发货仓库ID',
    `delivery_mode` VARCHAR(24) NOT NULL DEFAULT 'EXPRESS' COMMENT '配送方式(EXPRESS物流/SELF_DELIVERY自送/INSTALL含安装)',
    `carrier_id` BIGINT UNSIGNED NULL COMMENT '承运商ID',
    `tracking_no` VARCHAR(64) NULL COMMENT '物流运单号',
    `photo_keys_json` JSON NULL COMMENT '出库/配送照片Key列表',
    `status` VARCHAR(32) NOT NULL DEFAULT 'SHIPPED' COMMENT '状态(SHIPPED/DELIVERED/ACCEPTED/EXCEPTION)',
    `shipped_at` DATETIME(6) NOT NULL COMMENT '出库时间(UTC)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_supply_shipment_shipment_no` (`shipment_no`),
    KEY `idx_shipment_order` (`order_id`, `status`),
    KEY `idx_shipment_task` (`task_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='订单分批出库配送单';

-- 出库配送商品及赠品明细 (策略: A)
CREATE TABLE `supply_shipment_item` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `shipment_id` BIGINT UNSIGNED NOT NULL COMMENT '配送单ID',
    `order_item_id` BIGINT UNSIGNED NULL COMMENT '逻辑引用trade_order_item.id',
    `sku_id` BIGINT UNSIGNED NOT NULL COMMENT '逻辑引用catalog_sku.id',
    `is_gift` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否赠品行',
    `shipped_qty` INT NOT NULL COMMENT '本批实发件数',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_shipment_item_ship` (`shipment_id`),
    KEY `idx_shipment_item_orditem` (`order_item_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='出库配送商品及赠品明细';

-- 配送物流轨迹缓存 (策略: A)
CREATE TABLE `supply_shipment_tracking` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `shipment_id` BIGINT UNSIGNED NOT NULL COMMENT '配送单ID',
    `carrier_code` VARCHAR(64) NULL COMMENT '承运商编码',
    `tracking_no` VARCHAR(64) NULL COMMENT '运单号',
    `latest_state` VARCHAR(32) NOT NULL DEFAULT 'IN_TRANSIT' COMMENT '最新物流状态',
    `signed_at` DATETIME(6) NULL COMMENT '第三方回传签收时间(UTC)',
    `nodes_json` JSON NULL COMMENT '轨迹节点数组JSON',
    `synced_at` DATETIME(6) NOT NULL COMMENT '最近同步时间(UTC)',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_supply_shipment_tracking_shipment_id` (`shipment_id`),
    KEY `idx_tracking_sync` (`latest_state`, `synced_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='配送物流轨迹缓存';

-- 订单赠品发放与退货回收流水(只追加) (策略: A)
CREATE TABLE `supply_order_gift_movement` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `order_id` BIGINT UNSIGNED NOT NULL COMMENT '逻辑引用trade_order.id',
    `shipment_id` BIGINT UNSIGNED NULL COMMENT '关联配送单ID',
    `aftersale_id` BIGINT UNSIGNED NULL COMMENT '关联售后单ID(退货回收时)',
    `gift_sku_id` BIGINT UNSIGNED NOT NULL COMMENT '赠品SKU ID',
    `direction` VARCHAR(16) NOT NULL COMMENT '方向(OUT发放/RETURN回收)',
    `qty` INT NOT NULL COMMENT '变动件数',
    `occurred_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '发生时间(UTC)',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_gift_move_order` (`order_id`, `direction`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='订单赠品发放与退货回收流水(只追加)';

-- 客户交付拒收与少交异常裁定 (策略: A)
CREATE TABLE `supply_delivery_exception` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `shipment_id` BIGINT UNSIGNED NOT NULL COMMENT '配送单ID',
    `order_id` BIGINT UNSIGNED NOT NULL COMMENT '逻辑引用trade_order.id',
    `order_item_id` BIGINT UNSIGNED NOT NULL COMMENT '逻辑引用trade_order_item.id',
    `exception_type` VARCHAR(32) NOT NULL COMMENT '异常类型(PARTIAL_REJECT/SHORT_DELIVERY/DAMAGED)',
    `affected_qty` INT NOT NULL COMMENT '异常影响件数',
    `resolution` VARCHAR(32) NULL COMMENT '裁定方案(RESHIP补发/SHORT_CLOSE少交结单)',
    `evidence_keys_json` JSON NULL COMMENT '客户同意/仓配核量凭据Key列表',
    `status` VARCHAR(32) NOT NULL DEFAULT 'OPEN' COMMENT '状态(OPEN/RESOLVED)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_deliv_exc_order` (`order_id`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='客户交付拒收与少交异常裁定';
