-- 模块脚本：03_identity_customer.sql（共 10 张表）

-- 商城自然人用户主档 (策略: A)
CREATE TABLE `identity_user` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `user_no` VARCHAR(32) NOT NULL COMMENT '用户业务编号',
    `display_name` VARCHAR(128) NULL COMMENT '昵称/展示名',
    `avatar_key` VARCHAR(512) NULL COMMENT '头像对象存储Key',
    `verified_phone` VARCHAR(24) NULL COMMENT '已核验手机号',
    `status` VARCHAR(32) NOT NULL DEFAULT 'ACTIVE' COMMENT '状态(ACTIVE/FROZEN)',
    `last_login_at` DATETIME(6) NULL COMMENT '最近登录时间(UTC)',
    `remark` VARCHAR(500) NULL COMMENT '运营备注',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_identity_user_user_no` (`user_no`),
    UNIQUE KEY `uk_identity_user_verified_phone` (`verified_phone`),
    KEY `idx_identity_user_status` (`status`, `created_at`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='商城自然人用户主档';

-- 微信登录身份绑定 (策略: A)
CREATE TABLE `identity_wechat_binding` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `user_id` BIGINT UNSIGNED NOT NULL COMMENT '商城用户ID',
    `app_id` VARCHAR(64) NOT NULL COMMENT '微信应用AppID',
    `open_id` VARCHAR(128) NOT NULL COMMENT '微信OpenID',
    `union_id` VARCHAR(128) NULL COMMENT '微信UnionID',
    `bind_status` VARCHAR(32) NOT NULL DEFAULT 'BOUND' COMMENT '绑定状态(BOUND/UNBOUND)',
    `bound_at` DATETIME(6) NOT NULL COMMENT '绑定时间(UTC)',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_wechat_app_openid` (`app_id`, `open_id`),
    KEY `idx_wechat_user` (`user_id`),
    KEY `idx_wechat_unionid` (`union_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='微信登录身份绑定';

-- 个人收货地址簿 (策略: C)
CREATE TABLE `customer_user_address` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `user_id` BIGINT UNSIGNED NOT NULL COMMENT '逻辑引用identity_user.id',
    `receiver_name` VARCHAR(80) NOT NULL COMMENT '收货人姓名',
    `receiver_phone` VARCHAR(24) NOT NULL COMMENT '收货人手机号',
    `province_code` VARCHAR(12) NOT NULL COMMENT '省级区划码',
    `city_code` VARCHAR(12) NOT NULL COMMENT '市级区划码',
    `district_code` VARCHAR(12) NOT NULL COMMENT '区县区划码',
    `detail_address` VARCHAR(255) NOT NULL COMMENT '详细地址',
    `is_default` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否默认地址',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_user_addr_user` (`user_id`, `is_default`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='个人收货地址簿';

-- 俱乐部档案主表 (策略: A)
CREATE TABLE `customer_club` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `club_code` VARCHAR(64) NOT NULL COMMENT '俱乐部业务编号',
    `name` VARCHAR(128) NOT NULL COMMENT '俱乐部名称',
    `status` VARCHAR(32) NOT NULL DEFAULT 'ENABLED' COMMENT '状态(ENABLED/DISABLED)',
    `level_code` VARCHAR(32) NOT NULL DEFAULT 'NORMAL' COMMENT '当前等级(NORMAL/C/B/A)',
    `total_completed_amount` DECIMAL(18,2) NOT NULL DEFAULT 0.00 COMMENT '累计已完成商品净成交额',
    `province_code` VARCHAR(12) NULL COMMENT '省级区划码',
    `city_code` VARCHAR(12) NULL COMMENT '市级区划码',
    `district_code` VARCHAR(12) NULL COMMENT '区县区划码',
    `detail_address` VARCHAR(255) NULL COMMENT '经营地址',
    `invoice_title` VARCHAR(128) NULL COMMENT '默认开票抬头',
    `tax_no` VARCHAR(64) NULL COMMENT '默认税号',
    `owner_sales_id` BIGINT UNSIGNED NULL COMMENT '归属销售员工ID(逻辑引用iam_account.id)',
    `remark` VARCHAR(500) NULL COMMENT '备注',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_customer_club_club_code` (`club_code`),
    KEY `idx_customer_club_sales` (`owner_sales_id`, `status`, `id`),
    KEY `idx_customer_club_region` (`province_code`, `city_code`, `id`),
    KEY `idx_customer_club_name` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='俱乐部档案主表';

-- 俱乐部采购角色(负责人/店长) (策略: A)
CREATE TABLE `customer_club_purchase_role` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `club_id` BIGINT UNSIGNED NOT NULL COMMENT '俱乐部ID',
    `user_id` BIGINT UNSIGNED NULL COMMENT '逻辑引用identity_user.id',
    `role_type` VARCHAR(32) NOT NULL COMMENT '角色类型(OWNER负责人/MANAGER店长)',
    `member_name` VARCHAR(80) NOT NULL COMMENT '成员姓名',
    `member_phone` VARCHAR(24) NOT NULL COMMENT '成员登记手机号',
    `status` VARCHAR(32) NOT NULL DEFAULT 'ACTIVE' COMMENT '状态(ACTIVE/REVOKED)',
    `effective_at` DATETIME(6) NOT NULL COMMENT '生效时间(UTC)',
    `revoked_at` DATETIME(6) NULL COMMENT '撤权时间(UTC)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_club_role_club` (`club_id`, `status`, `role_type`),
    KEY `idx_club_role_phone` (`member_phone`, `status`),
    KEY `idx_club_role_user` (`user_id`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='俱乐部采购角色(负责人/店长)';

-- 俱乐部常用收货地址 (策略: B)
CREATE TABLE `customer_club_address` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `club_id` BIGINT UNSIGNED NOT NULL COMMENT '俱乐部ID',
    `receiver_name` VARCHAR(80) NOT NULL COMMENT '收货人姓名',
    `receiver_phone` VARCHAR(24) NOT NULL COMMENT '收货人手机号',
    `province_code` VARCHAR(12) NOT NULL COMMENT '省级区划码',
    `city_code` VARCHAR(12) NOT NULL COMMENT '市级区划码',
    `district_code` VARCHAR(12) NOT NULL COMMENT '区县区划码',
    `detail_address` VARCHAR(255) NOT NULL COMMENT '详细地址',
    `is_default` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否默认地址',
    `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标记(1已删/0未删)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_club_addr_club` (`club_id`, `deleted`, `is_default`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='俱乐部常用收货地址';

-- 俱乐部资质附件 (策略: B)
CREATE TABLE `customer_club_attachment` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `club_id` BIGINT UNSIGNED NOT NULL COMMENT '俱乐部ID',
    `category` VARCHAR(32) NOT NULL COMMENT '附件分类(LICENSE/CONTRACT/OTHER)',
    `file_name` VARCHAR(200) NOT NULL COMMENT '原始文件名',
    `file_key` VARCHAR(512) NOT NULL COMMENT '受控文件Key',
    `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标记(1已删/0未删)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_club_attach_club` (`club_id`, `deleted`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='俱乐部资质附件';

-- 俱乐部等级规则版本 (策略: A)
CREATE TABLE `customer_club_level_rule` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `rule_version` VARCHAR(32) NOT NULL COMMENT '规则版本号',
    `level_code` VARCHAR(32) NOT NULL COMMENT '等级编码(C/B/A)',
    `level_name` VARCHAR(64) NOT NULL COMMENT '等级名称',
    `min_completed_amount` DECIMAL(18,2) NOT NULL COMMENT '升级门槛净消费额',
    `discount_rate` DECIMAL(10,4) NOT NULL COMMENT '折扣率(如0.8000)',
    `status` VARCHAR(32) NOT NULL DEFAULT 'ACTIVE' COMMENT '状态(DRAFT/ACTIVE/RETIRED)',
    `effective_at` DATETIME(6) NOT NULL COMMENT '生效时间(UTC)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_club_level_rule` (`rule_version`, `level_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='俱乐部等级规则版本';

-- 俱乐部等级变更轨迹(只追加) (策略: A)
CREATE TABLE `customer_club_level_change` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `club_id` BIGINT UNSIGNED NOT NULL COMMENT '俱乐部ID',
    `from_level_code` VARCHAR(32) NOT NULL COMMENT '变更前等级',
    `to_level_code` VARCHAR(32) NOT NULL COMMENT '变更后等级',
    `rule_id` BIGINT UNSIGNED NULL COMMENT '依据的等级规则ID',
    `change_reason` VARCHAR(255) NOT NULL COMMENT '变更原因',
    `snapshot_amount` DECIMAL(18,2) NOT NULL COMMENT '变更时累计净成交额快照',
    `occurred_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '变更时间(UTC)',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_club_level_chg_club` (`club_id`, `occurred_at`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='俱乐部等级变更轨迹(只追加)';

-- 俱乐部历史订单专项授权 (策略: A)
CREATE TABLE `customer_club_order_access_grant` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `club_id` BIGINT UNSIGNED NOT NULL COMMENT '俱乐部ID',
    `grantee_user_id` BIGINT UNSIGNED NOT NULL COMMENT '被授权商城用户ID',
    `grant_scope` VARCHAR(32) NOT NULL COMMENT '授权范围(VIEW_HISTORY/AFTERSALE_PROXY)',
    `status` VARCHAR(32) NOT NULL DEFAULT 'ACTIVE' COMMENT '状态(ACTIVE/REVOKED)',
    `effective_at` DATETIME(6) NOT NULL COMMENT '生效时间(UTC)',
    `revoked_at` DATETIME(6) NULL COMMENT '撤权时间(UTC)',
    `reason` VARCHAR(255) NULL COMMENT '授权/撤权说明',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_club_grant_user` (`grantee_user_id`, `club_id`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='俱乐部历史订单专项授权';
