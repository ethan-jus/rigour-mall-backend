-- 模块脚本：07_trade_aftersale.sql（共 16 张表）

-- 交易公共参数版本 (策略: A)
CREATE TABLE `trade_policy_version` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `policy_version` VARCHAR(32) NOT NULL COMMENT '策略版本号',
    `pay_timeout_minutes` INT NOT NULL DEFAULT 30 COMMENT '现金单待付款超时关单分钟数',
    `remind_cooldown_minutes` INT NOT NULL DEFAULT 60 COMMENT '提醒发货冷却分钟数',
    `status` VARCHAR(32) NOT NULL DEFAULT 'ACTIVE' COMMENT '状态(DRAFT/ACTIVE/RETIRED)',
    `effective_at` DATETIME(6) NOT NULL COMMENT '生效时间(UTC)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_trade_policy_version_policy_version` (`policy_version`),
    KEY `idx_trade_policy_status` (`status`, `effective_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='交易公共参数版本';

-- 采购单明细(购物车) (策略: C)
CREATE TABLE `trade_cart_item` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `user_id` BIGINT UNSIGNED NOT NULL COMMENT '逻辑引用identity_user.id',
    `club_id` BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '俱乐部ID(0表示个人采购)',
    `listing_id` BIGINT UNSIGNED NOT NULL COMMENT '逻辑引用catalog_listing.id',
    `sku_id` BIGINT UNSIGNED NOT NULL COMMENT '逻辑引用catalog_sku.id',
    `quantity` INT NOT NULL DEFAULT 1 COMMENT '购买件数',
    `selected` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否勾选结算',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_cart_user_club_sku` (`user_id`, `club_id`, `sku_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='采购单明细(购物车)';

-- 销售订单主表 (策略: A)
CREATE TABLE `trade_order` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `order_no` VARCHAR(32) NOT NULL COMMENT '订单号',
    `idempotency_key` VARCHAR(64) NULL COMMENT '下单幂等防重键',
    `order_type` VARCHAR(24) NOT NULL COMMENT '主体类型(PERSONAL个人/CLUB俱乐部)',
    `pay_mode` VARCHAR(24) NOT NULL COMMENT '支付方式(CASH现金/CREDIT账期)',
    `user_id` BIGINT UNSIGNED NOT NULL COMMENT '下单用户ID',
    `club_id` BIGINT UNSIGNED NULL COMMENT '采购俱乐部ID',
    `sales_owner_id` BIGINT UNSIGNED NULL COMMENT '归属销售员工ID',
    `policy_version_id` BIGINT UNSIGNED NULL COMMENT '创建时冻结交易策略版本ID',
    `current_price_version_id` BIGINT UNSIGNED NULL COMMENT '当前生效报价版本ID',
    `goods_amount` DECIMAL(18,2) NOT NULL COMMENT '商品原价总额',
    `discount_amount` DECIMAL(18,2) NOT NULL DEFAULT 0.00 COMMENT '优惠折扣总额',
    `payable_amount` DECIMAL(18,2) NOT NULL COMMENT '当前应付总额',
    `status` VARCHAR(32) NOT NULL COMMENT '状态(PENDING_PAY/PENDING_SIGN/TO_SHIP/PARTIAL_SHIPPED/SHIPPED/COMPLETED/CANCELLED/CLOSED)',
    `buyer_remark` VARCHAR(500) NULL COMMENT '买家下单备注',
    `cancel_reason` VARCHAR(255) NULL COMMENT '取消/关闭原因',
    `pay_expire_at` DATETIME(6) NULL COMMENT '现金单支付截止时间(UTC)',
    `paid_at` DATETIME(6) NULL COMMENT '支付放行时间(UTC)',
    `completed_at` DATETIME(6) NULL COMMENT '整单完成时间(UTC)',
    `cancelled_at` DATETIME(6) NULL COMMENT '取消/关闭时间(UTC)',
    `last_reminded_at` DATETIME(6) NULL COMMENT '最近提醒发货时间(UTC)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_trade_order_order_no` (`order_no`),
    CONSTRAINT `chk_trade_order_number` CHECK (id > 0 AND CAST(order_no AS BINARY) = CAST(CONCAT('DD', id) AS BINARY)),
    UNIQUE KEY `uk_trade_order_idempotency_key` (`idempotency_key`),
    KEY `idx_order_user` (`user_id`, `status`, `id`),
    KEY `idx_order_club` (`club_id`, `status`, `id`),
    KEY `idx_order_sales` (`sales_owner_id`, `status`, `id`),
    KEY `idx_order_expire` (`status`, `pay_expire_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='销售订单主表';

-- 订单商品价格与箱规快照 (策略: A)
CREATE TABLE `trade_order_item` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `order_id` BIGINT UNSIGNED NOT NULL COMMENT '订单ID',
    `listing_id` BIGINT UNSIGNED NOT NULL COMMENT '在售发布ID',
    `spu_id` BIGINT UNSIGNED NOT NULL COMMENT 'SPU ID',
    `sku_id` BIGINT UNSIGNED NOT NULL COMMENT 'SKU ID',
    `spu_name_snapshot` VARCHAR(160) NOT NULL COMMENT '下单时商品名称快照',
    `sku_spec_snapshot` VARCHAR(255) NOT NULL COMMENT '下单时规格快照',
    `pieces_per_box` INT NOT NULL DEFAULT 1 COMMENT '下单时箱规换算件数',
    `ordered_qty` INT NOT NULL COMMENT '订购件数',
    `shipped_qty` INT NOT NULL DEFAULT 0 COMMENT '累计实发件数',
    `accepted_qty` INT NOT NULL DEFAULT 0 COMMENT '累计有效签收件数',
    `unit_price` DECIMAL(18,2) NOT NULL COMMENT '成交单价快照',
    `line_payable_amount` DECIMAL(18,2) NOT NULL COMMENT '行应付小计',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_order_item_order` (`order_id`),
    KEY `idx_order_item_sku` (`sku_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='订单商品价格与箱规快照';

-- 订单独立收货地址快照 (策略: A)
CREATE TABLE `trade_order_address_snapshot` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `order_id` BIGINT UNSIGNED NOT NULL COMMENT '订单ID',
    `source_address_id` BIGINT UNSIGNED NULL COMMENT '来源地址簿ID',
    `receiver_name` VARCHAR(80) NOT NULL COMMENT '收货人',
    `receiver_phone` VARCHAR(24) NOT NULL COMMENT '收货手机号',
    `province_code` VARCHAR(12) NOT NULL COMMENT '省级区划码',
    `city_code` VARCHAR(12) NOT NULL COMMENT '市级区划码',
    `district_code` VARCHAR(12) NOT NULL COMMENT '区县区划码',
    `detail_address` VARCHAR(255) NOT NULL COMMENT '详细地址',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_trade_order_address_snapshot_order_id` (`order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='订单独立收货地址快照';

-- 订单报价与销售特权调价版本 (策略: A)
CREATE TABLE `trade_order_price_version` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `order_id` BIGINT UNSIGNED NOT NULL COMMENT '订单ID',
    `version_no` INT NOT NULL COMMENT '版本号(1起递增)',
    `source_type` VARCHAR(32) NOT NULL COMMENT '来源(SYSTEM_QUOTE/SALES_ADJUST/SALES_RESTORE)',
    `original_amount` DECIMAL(18,2) NOT NULL COMMENT '调前金额',
    `discount_rate` DECIMAL(10,4) NULL COMMENT '适用折扣率',
    `adjusted_amount` DECIMAL(18,2) NOT NULL COMMENT '本版应付金额',
    `reason` VARCHAR(255) NULL COMMENT '调价说明',
    `operator_id` BIGINT UNSIGNED NULL COMMENT '调价操作人员工ID',
    `is_active` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否当前有效版本',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_price_ver_ord_no` (`order_id`, `version_no`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='订单报价与销售特权调价版本';

-- 订单随单赠品明细 (策略: A)
CREATE TABLE `trade_order_gift` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `order_id` BIGINT UNSIGNED NOT NULL COMMENT '订单ID',
    `promo_rule_id` BIGINT UNSIGNED NOT NULL COMMENT '促销规则ID',
    `gift_sku_id` BIGINT UNSIGNED NOT NULL COMMENT '赠品SKU ID',
    `gift_name_snapshot` VARCHAR(160) NOT NULL COMMENT '赠品名称快照',
    `planned_qty` INT NOT NULL COMMENT '应赠件数',
    `delivered_qty` INT NOT NULL DEFAULT 0 COMMENT '已发件数',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_order_gift_order` (`order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='订单随单赠品明细';

-- 订单状态流转日志(只追加) (策略: A)
CREATE TABLE `trade_order_status_log` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `order_id` BIGINT UNSIGNED NOT NULL COMMENT '订单ID',
    `from_status` VARCHAR(32) NULL COMMENT '变更前状态',
    `to_status` VARCHAR(32) NOT NULL COMMENT '变更后状态',
    `operator_type` VARCHAR(16) NOT NULL COMMENT '操作方(CUSTOMER/STAFF/SYSTEM)',
    `operator_id` BIGINT UNSIGNED NULL COMMENT '操作人ID',
    `remark` VARCHAR(255) NULL COMMENT '流转说明',
    `occurred_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '发生时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_order_log_order` (`order_id`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='订单状态流转日志(只追加)';

-- 俱乐部下单负责人短信验码记录 (策略: A)
CREATE TABLE `trade_club_order_verification` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `order_id` BIGINT UNSIGNED NULL COMMENT '下单后回填订单ID',
    `club_id` BIGINT UNSIGNED NOT NULL COMMENT '俱乐部ID',
    `target_phone` VARCHAR(24) NOT NULL COMMENT '接收验证码的负责人手机号',
    `challenge_no` VARCHAR(64) NOT NULL COMMENT '挑战唯一编号',
    `code_hash` VARCHAR(128) NOT NULL COMMENT '验证码摘要(严禁明文落库)',
    `status` VARCHAR(24) NOT NULL DEFAULT 'PENDING' COMMENT '状态(PENDING/VERIFIED/EXPIRED)',
    `verified_at` DATETIME(6) NULL COMMENT '核验通过时间(UTC)',
    `expires_at` DATETIME(6) NOT NULL COMMENT '过期时间(UTC)',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_trade_club_order_verification_challenge_no` (`challenge_no`),
    KEY `idx_club_verify_club` (`club_id`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='俱乐部下单负责人短信验码记录';

-- 客户配送签收确认记录 (策略: A)
CREATE TABLE `trade_delivery_acceptance` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `order_id` BIGINT UNSIGNED NOT NULL COMMENT '订单ID',
    `shipment_id` BIGINT UNSIGNED NOT NULL COMMENT '逻辑引用supply_shipment.id',
    `accept_mode` VARCHAR(24) NOT NULL COMMENT '签收方式(BUYER_CONFIRM/STAFF_PROOF/AUTO_TIMEOUT)',
    `confirmer_id` BIGINT UNSIGNED NULL COMMENT '确认人ID',
    `proof_keys_json` JSON NULL COMMENT '签收凭证照片Key列表',
    `accepted_at` DATETIME(6) NOT NULL COMMENT '有效签收时间(UTC)',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_accept_order` (`order_id`),
    UNIQUE KEY `uk_accept_shipment` (`shipment_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='客户配送签收确认记录';

-- 客户签收逐行实签明细 (策略: A)
CREATE TABLE `trade_delivery_acceptance_item` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `acceptance_id` BIGINT UNSIGNED NOT NULL COMMENT '签收记录ID',
    `order_item_id` BIGINT UNSIGNED NOT NULL COMMENT '订单商品行ID',
    `accepted_qty` INT NOT NULL DEFAULT 0 COMMENT '有效实签件数',
    `rejected_qty` INT NOT NULL DEFAULT 0 COMMENT '拒收件数',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_accept_item_acc` (`acceptance_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='客户签收逐行实签明细';

-- 商品售后退换货申请主单 (策略: A)
CREATE TABLE `aftersale_request` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `aftersale_no` VARCHAR(32) NOT NULL COMMENT '售后单号',
    `order_id` BIGINT UNSIGNED NOT NULL COMMENT '逻辑引用trade_order.id',
    `user_id` BIGINT UNSIGNED NOT NULL COMMENT '申请用户ID',
    `club_id` BIGINT UNSIGNED NULL COMMENT '所属俱乐部ID',
    `aftersale_type` VARCHAR(24) NOT NULL COMMENT '类型(RETURN_REFUND退货退款/EXCHANGE换货)',
    `source_channel` VARCHAR(24) NOT NULL DEFAULT 'MINI' COMMENT '发起渠道(MINI买家/ADMIN后台代办)',
    `status` VARCHAR(32) NOT NULL DEFAULT 'PENDING_REVIEW' COMMENT '状态(PENDING_REVIEW/APPROVED/RETURNING/INSPECTING/COMPLETED/REJECTED/CANCELLED)',
    `reason_code` VARCHAR(32) NOT NULL COMMENT '售后原因字典编码',
    `reason_detail` VARCHAR(500) NULL COMMENT '原因补充说明',
    `refund_amount` DECIMAL(18,2) NOT NULL DEFAULT 0.00 COMMENT '预计/核定退款金额',
    `return_tracking_no` VARCHAR(64) NULL COMMENT '买家退回运单号',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_aftersale_request_aftersale_no` (`aftersale_no`),
    KEY `idx_aftersale_order` (`order_id`, `status`, `id`),
    KEY `idx_aftersale_user` (`user_id`, `status`, `id`),
    KEY `idx_aftersale_status` (`status`, `updated_at`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='商品售后退换货申请主单';

-- 售后申请商品明细 (策略: A)
CREATE TABLE `aftersale_request_item` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `aftersale_id` BIGINT UNSIGNED NOT NULL COMMENT '售后单ID',
    `order_item_id` BIGINT UNSIGNED NOT NULL COMMENT '订单商品行ID',
    `shipment_id` BIGINT UNSIGNED NULL COMMENT '原发货配送单ID',
    `sku_id` BIGINT UNSIGNED NOT NULL COMMENT 'SKU ID',
    `applied_qty` INT NOT NULL COMMENT '申请退换件数',
    `approved_qty` INT NOT NULL DEFAULT 0 COMMENT '审核同意件数',
    `warehouse_received_qty` INT NOT NULL DEFAULT 0 COMMENT '仓库质检实收件数',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_afs_item_req` (`aftersale_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='售后申请商品明细';

-- 售后审核与质检事件(只追加) (策略: A)
CREATE TABLE `aftersale_event` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `aftersale_id` BIGINT UNSIGNED NOT NULL COMMENT '售后单ID',
    `event_type` VARCHAR(32) NOT NULL COMMENT '事件类型(REVIEW/RETURN_SHIP/WAREHOUSE_CHECK/EXCHANGE_SHIP/CLOSE)',
    `operator_id` BIGINT UNSIGNED NULL COMMENT '操作人ID',
    `remark` VARCHAR(500) NULL COMMENT '处理意见',
    `occurred_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '发生时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_afs_event_req` (`aftersale_id`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='售后审核与质检事件(只追加)';

-- 售后事件实收商品行 (策略: A)
CREATE TABLE `aftersale_event_item` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `event_id` BIGINT UNSIGNED NOT NULL COMMENT '售后事件ID',
    `request_item_id` BIGINT UNSIGNED NOT NULL COMMENT '售后申请明细ID',
    `processed_qty` INT NOT NULL COMMENT '本次处理件数',
    `quality_result` VARCHAR(24) NULL COMMENT '质检结果(QUALIFIED/DAMAGED/REJECTED)',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_afs_ev_item_ev` (`event_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='售后事件实收商品行';

-- 售后照片凭证 (策略: A)
CREATE TABLE `aftersale_evidence` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `aftersale_id` BIGINT UNSIGNED NOT NULL COMMENT '售后单ID',
    `stage` VARCHAR(24) NOT NULL COMMENT '阶段(APPLY买家申请/WAREHOUSE_CHECK仓库收货/EXCHANGE_SHIP换货发货)',
    `file_key` VARCHAR(512) NOT NULL COMMENT '受控图片Key',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_afs_evid_req` (`aftersale_id`, `stage`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='售后照片凭证';
