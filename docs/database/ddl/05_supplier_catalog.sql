-- 模块脚本：05_supplier_catalog.sql（共 13 张表）

-- 供应商档案主表 (策略: B)
CREATE TABLE `supply_supplier` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `supplier_code` VARCHAR(64) NOT NULL COMMENT '供应商编号(永久唯一不复用)',
    `name` VARCHAR(128) NOT NULL COMMENT '供应商全称',
    `cooperation_status` VARCHAR(32) NOT NULL DEFAULT 'COOPERATING' COMMENT '合作状态(COOPERATING/PAUSED/TERMINATED)',
    `enabled` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '独立启停标记',
    `credit_code` VARCHAR(64) NULL COMMENT '统一社会信用代码',
    `province_code` VARCHAR(12) NULL COMMENT '省级区划码',
    `city_code` VARCHAR(12) NULL COMMENT '市级区划码',
    `detail_address` VARCHAR(255) NULL COMMENT '详细地址',
    `remark` VARCHAR(500) NULL COMMENT '备注',
    `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标记(1已删/0未删)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_supply_supplier_supplier_code` (`supplier_code`),
    KEY `idx_supplier_status` (`deleted`, `enabled`, `cooperation_status`, `id`),
    KEY `idx_supplier_name` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='供应商档案主表';

-- 供应商联系人 (策略: B)
CREATE TABLE `supply_supplier_contact` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `supplier_id` BIGINT UNSIGNED NOT NULL COMMENT '供应商ID',
    `contact_name` VARCHAR(80) NOT NULL COMMENT '联系人姓名',
    `phone` VARCHAR(24) NOT NULL COMMENT '联系电话',
    `email` VARCHAR(128) NULL COMMENT '电子邮箱',
    `position` VARCHAR(64) NULL COMMENT '职位',
    `is_default` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否默认联系人',
    `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标记(1已删/0未删)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_supplier_contact_sup` (`supplier_id`, `deleted`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='供应商联系人';

-- 供应商对公银行账户 (策略: B)
CREATE TABLE `supply_supplier_bank_account` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `supplier_id` BIGINT UNSIGNED NOT NULL COMMENT '供应商ID',
    `account_name` VARCHAR(128) NOT NULL COMMENT '开户名称',
    `bank_name` VARCHAR(128) NOT NULL COMMENT '开户银行',
    `account_no` VARCHAR(64) NOT NULL COMMENT '银行账号',
    `branch_name` VARCHAR(128) NULL COMMENT '开户支行',
    `is_default` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否默认收款账户',
    `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标记(1已删/0未删)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_supplier_bank_sup` (`supplier_id`, `deleted`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='供应商对公银行账户';

-- 供应商资质证照 (策略: B)
CREATE TABLE `supply_supplier_certificate` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `supplier_id` BIGINT UNSIGNED NOT NULL COMMENT '供应商ID',
    `cert_type` VARCHAR(32) NOT NULL COMMENT '证照类型(字典编码)',
    `cert_no` VARCHAR(64) NULL COMMENT '证照编号',
    `file_key` VARCHAR(512) NOT NULL COMMENT '受控证照文件Key',
    `expires_on` DATE NULL COMMENT '证照到期日期',
    `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标记(1已删/0未删)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_supplier_cert_sup` (`supplier_id`, `deleted`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='供应商资质证照';

-- 供应商可供商品报价行 (策略: B)
CREATE TABLE `supply_supplier_offer` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `supplier_id` BIGINT UNSIGNED NOT NULL COMMENT '供应商ID',
    `spu_id` BIGINT UNSIGNED NOT NULL COMMENT '逻辑引用catalog_spu.id',
    `sku_id` BIGINT UNSIGNED NULL COMMENT '逻辑引用catalog_sku.id',
    `supply_price` DECIMAL(18,2) NOT NULL COMMENT '供货参考价',
    `quote_unit` VARCHAR(32) NOT NULL COMMENT '报价计价单位',
    `min_order_qty` INT NOT NULL DEFAULT 1 COMMENT '最小起订量',
    `valid_from` DATE NULL COMMENT '报价生效日',
    `valid_to` DATE NULL COMMENT '报价失效日',
    `enabled` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '启用标记',
    `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标记(1已删/0未删)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_supplier_offer_sup` (`supplier_id`, `deleted`, `enabled`),
    KEY `idx_supplier_offer_spu` (`spu_id`, `deleted`, `enabled`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='供应商可供商品报价行';

-- 商品品类 (策略: B)
CREATE TABLE `catalog_category` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `code` VARCHAR(64) NOT NULL COMMENT '品类编码(永久唯一)',
    `name` VARCHAR(80) NOT NULL COMMENT '品类名称',
    `parent_id` BIGINT UNSIGNED NULL COMMENT '上级品类ID',
    `level` TINYINT NOT NULL DEFAULT 1 COMMENT '层级(1/2/3)',
    `sort_order` INT NOT NULL DEFAULT 0 COMMENT '排序值',
    `default_credit_term_code` VARCHAR(32) NULL COMMENT '默认账期档位编码',
    `enabled` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '启用标记',
    `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标记(1已删/0未删)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_catalog_category_code` (`code`),
    KEY `idx_category_parent` (`deleted`, `parent_id`, `sort_order`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='商品品类';

-- 商品主档SPU (策略: B)
CREATE TABLE `catalog_spu` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `code` VARCHAR(64) NOT NULL COMMENT '商品主档编码(永久唯一)',
    `name` VARCHAR(160) NOT NULL COMMENT '商品名称',
    `category_id` BIGINT UNSIGNED NOT NULL COMMENT '所属品类ID',
    `supplier_id` BIGINT UNSIGNED NULL COMMENT '默认供应商ID(逻辑引用supply_supplier.id)',
    `brand_name` VARCHAR(80) NULL COMMENT '品牌名称',
    `unit_name` VARCHAR(32) NOT NULL DEFAULT '件' COMMENT '基本计量单位',
    `master_status` VARCHAR(32) NOT NULL DEFAULT 'DRAFT' COMMENT '主档状态(DRAFT/ACTIVE/DISCONTINUED)',
    `enabled` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '启用标记',
    `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标记(1已删/0未删)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_catalog_spu_code` (`code`),
    KEY `idx_spu_category` (`deleted`, `category_id`, `id`),
    KEY `idx_spu_supplier` (`deleted`, `supplier_id`, `id`),
    KEY `idx_spu_status` (`deleted`, `master_status`, `enabled`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='商品主档SPU';

-- 商品规格与参数属性 (策略: C)
CREATE TABLE `catalog_product_attribute` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `spu_id` BIGINT UNSIGNED NOT NULL COMMENT '所属SPU ID',
    `attr_name` VARCHAR(64) NOT NULL COMMENT '属性名',
    `attr_value` VARCHAR(255) NOT NULL COMMENT '属性值',
    `sort_order` INT NOT NULL DEFAULT 0 COMMENT '排序值',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_prod_attr_spu` (`spu_id`, `sort_order`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='商品规格与参数属性';

-- 商品销售规格SKU (策略: A)
CREATE TABLE `catalog_sku` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `spu_id` BIGINT UNSIGNED NOT NULL COMMENT '所属SPU ID',
    `sku_code` VARCHAR(64) NOT NULL COMMENT 'SKU唯一编码',
    `spec_summary` VARCHAR(255) NOT NULL COMMENT '规格摘要展示',
    `spec_json` JSON NULL COMMENT '结构化规格KV',
    `base_price` DECIMAL(18,2) NOT NULL COMMENT '基准售价',
    `pieces_per_box` INT NOT NULL DEFAULT 1 COMMENT '箱规换算件数',
    `barcode` VARCHAR(64) NULL COMMENT '商品条形码',
    `status` VARCHAR(32) NOT NULL DEFAULT 'ENABLED' COMMENT '状态(ENABLED/DISABLED)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_catalog_sku_sku_code` (`sku_code`),
    KEY `idx_sku_spu` (`spu_id`, `status`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='商品销售规格SKU';

-- 小程序在售商品发布 (策略: A)
CREATE TABLE `catalog_listing` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `sku_id` BIGINT UNSIGNED NOT NULL COMMENT '关联SKU ID(每SKU至多1条发布)',
    `spu_id` BIGINT UNSIGNED NOT NULL COMMENT '所属SPU ID',
    `display_title` VARCHAR(200) NOT NULL COMMENT '小程序展示标题',
    `sale_price` DECIMAL(18,2) NOT NULL COMMENT '在售标价',
    `status` VARCHAR(32) NOT NULL DEFAULT 'DRAFT' COMMENT '状态(DRAFT/PUBLISHED/UNPUBLISHED/DISCONTINUED)',
    `sort_order` INT NOT NULL DEFAULT 0 COMMENT '排序值',
    `published_at` DATETIME(6) NULL COMMENT '发布时间(UTC)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_catalog_listing_sku_id` (`sku_id`),
    KEY `idx_listing_status` (`status`, `sort_order`, `id`),
    KEY `idx_listing_spu` (`spu_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='小程序在售商品发布';

-- 在售商品多图画廊 (策略: C)
CREATE TABLE `catalog_listing_image` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `listing_id` BIGINT UNSIGNED NOT NULL COMMENT '在售商品ID',
    `file_key` VARCHAR(512) NOT NULL COMMENT '受控图片Key',
    `sort_order` INT NOT NULL DEFAULT 0 COMMENT '排序值',
    `is_cover` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否主图',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_listing_img_lid` (`listing_id`, `sort_order`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='在售商品多图画廊';

-- 现金支付折扣周期与地区规则 (策略: A)
CREATE TABLE `catalog_cash_discount_rule` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `rule_code` VARCHAR(64) NOT NULL COMMENT '规则编码',
    `name` VARCHAR(120) NOT NULL COMMENT '规则名称',
    `province_codes_json` JSON NULL COMMENT '适用省级区划码列表',
    `min_order_amount` DECIMAL(18,2) NOT NULL DEFAULT 0.00 COMMENT '最低门槛金额',
    `discount_rate` DECIMAL(10,4) NOT NULL COMMENT '折扣率(如0.8000表示8折)',
    `valid_from` DATETIME(6) NOT NULL COMMENT '生效开始时间(UTC)',
    `valid_to` DATETIME(6) NULL COMMENT '生效截止时间(UTC)',
    `enabled` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '启用标记',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_catalog_cash_discount_rule_rule_code` (`rule_code`),
    KEY `idx_cash_disc_valid` (`enabled`, `valid_from`, `valid_to`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='现金支付折扣周期与地区规则';

-- 满赠促销活动规则 (策略: A)
CREATE TABLE `catalog_promo_gift_rule` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `rule_code` VARCHAR(64) NOT NULL COMMENT '规则编码',
    `name` VARCHAR(120) NOT NULL COMMENT '活动名称',
    `trigger_sku_id` BIGINT UNSIGNED NOT NULL COMMENT '触发满赠的SKU ID',
    `trigger_min_qty` INT NOT NULL DEFAULT 1 COMMENT '触发最低购买件数',
    `gift_sku_id` BIGINT UNSIGNED NOT NULL COMMENT '赠品SKU ID',
    `gift_qty` INT NOT NULL DEFAULT 1 COMMENT '赠送件数',
    `valid_from` DATETIME(6) NOT NULL COMMENT '生效开始时间(UTC)',
    `valid_to` DATETIME(6) NULL COMMENT '生效截止时间(UTC)',
    `enabled` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '启用标记',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_catalog_promo_gift_rule_rule_code` (`rule_code`),
    KEY `idx_promo_gift_sku` (`enabled`, `trigger_sku_id`, `valid_from`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='满赠促销活动规则';
