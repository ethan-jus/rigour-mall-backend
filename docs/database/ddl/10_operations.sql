-- 模块脚本：10_operations.sql（共 8 张表）

-- 商城用户浏览记录(只追加) (策略: A)
CREATE TABLE `operations_user_browse_event` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `user_id` BIGINT UNSIGNED NOT NULL COMMENT '商城用户ID',
    `club_id` BIGINT UNSIGNED NULL COMMENT '当时所选俱乐部ID',
    `listing_id` BIGINT UNSIGNED NULL COMMENT '在售发布ID',
    `spu_id` BIGINT UNSIGNED NOT NULL COMMENT '商品主档ID',
    `source_page` VARCHAR(32) NULL COMMENT '来源页面(HOME/CATEGORY/SEARCH/BANNER)',
    `browsed_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '浏览时间(UTC)',
    `duration_seconds` MEDIUMINT UNSIGNED NULL COMMENT '本次前台停留秒数，未采集为空',
    PRIMARY KEY (`id`),
    KEY `idx_browse_user_time` (`user_id`, `browsed_at`, `id`),
    KEY `idx_browse_spu_time` (`spu_id`, `browsed_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='商城用户浏览记录(只追加)';

-- 商城日度经营汇总读模型 (策略: A)
CREATE TABLE `operations_daily_sales_summary` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `stat_date` DATE NOT NULL COMMENT '统计日期(北京时间)',
    `category_id` BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '品类ID(0为全品类汇总)',
    `order_count` INT NOT NULL DEFAULT 0 COMMENT '有效下单数',
    `paid_order_count` INT NOT NULL DEFAULT 0 COMMENT '已支付/放行订单数',
    `order_amount` DECIMAL(18,2) NOT NULL DEFAULT 0.00 COMMENT '下单总额',
    `paid_amount` DECIMAL(18,2) NOT NULL DEFAULT 0.00 COMMENT '实收总额',
    `refund_amount` DECIMAL(18,2) NOT NULL DEFAULT 0.00 COMMENT '退款与调减总额',
    `active_club_count` INT NOT NULL DEFAULT 0 COMMENT '活跃下单俱乐部数',
    `refreshed_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '最近刷新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_ops_daily_date_cat` (`stat_date`, `category_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='商城日度经营汇总读模型';

-- 地区与俱乐部实时数据中心读模型 (策略: A)
CREATE TABLE `operations_region_sales_summary` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `stat_date` DATE NOT NULL COMMENT '统计日期(北京时间)',
    `province_code` VARCHAR(12) NOT NULL COMMENT '省级区划码(未知记UNKNOWN)',
    `city_code` VARCHAR(12) NOT NULL COMMENT '市级区划码',
    `warehouse_id` BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '履约仓库ID(0未分配)',
    `club_id` BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '俱乐部ID(0个人单汇总)',
    `order_count` INT NOT NULL DEFAULT 0 COMMENT '订单数',
    `net_sales_amount` DECIMAL(18,2) NOT NULL DEFAULT 0.00 COMMENT '净成交额',
    `receivable_amount` DECIMAL(18,2) NOT NULL DEFAULT 0.00 COMMENT '应收挂账额',
    `received_amount` DECIMAL(18,2) NOT NULL DEFAULT 0.00 COMMENT '已回款额',
    `refreshed_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '最近刷新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_ops_region_dim` (`stat_date`, `province_code`, `city_code`, `warehouse_id`, `club_id`),
    KEY `idx_ops_region_prov` (`province_code`, `stat_date`),
    KEY `idx_ops_region_club` (`club_id`, `stat_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='地区与俱乐部实时数据中心读模型';

-- 小程序首页Banner轮播图 (策略: B)
CREATE TABLE `operations_banner` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `title` VARCHAR(120) NOT NULL COMMENT 'Banner标题',
    `image_key` VARCHAR(512) NOT NULL COMMENT '图片对象存储Key',
    `target_type` VARCHAR(24) NOT NULL COMMENT '跳转类型(LISTING/CATEGORY/NOTICE/NONE)',
    `target_id` BIGINT UNSIGNED NULL COMMENT '跳转目标ID',
    `target_url` VARCHAR(512) NULL COMMENT '自定义跳转路径',
    `sort_order` INT NOT NULL DEFAULT 0 COMMENT '排序值',
    `start_at` DATETIME(6) NOT NULL COMMENT '排期开始时间(UTC)',
    `end_at` DATETIME(6) NULL COMMENT '排期截止时间(UTC)',
    `enabled` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '上架标记',
    `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标记(1已删/0未删)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_ops_banner_active` (`deleted`, `enabled`, `start_at`, `end_at`, `sort_order`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='小程序首页Banner轮播图';

-- 小程序平台公告 (策略: B)
CREATE TABLE `operations_announcement` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `title` VARCHAR(160) NOT NULL COMMENT '公告标题',
    `content` TEXT NOT NULL COMMENT '公告正文',
    `start_at` DATETIME(6) NOT NULL COMMENT '发布开始时间(UTC)',
    `end_at` DATETIME(6) NULL COMMENT '下线截止时间(UTC)',
    `enabled` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '发布标记',
    `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标记(1已删/0未删)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_ops_notice_active` (`deleted`, `enabled`, `start_at`, `end_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='小程序平台公告';

-- 首页热销推荐商品与阈值配置 (策略: B)
CREATE TABLE `operations_hot_recommendation` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `listing_id` BIGINT UNSIGNED NOT NULL COMMENT '在售发布ID',
    `mode` VARCHAR(24) NOT NULL DEFAULT 'MANUAL' COMMENT '模式(MANUAL手动推荐/THRESHOLD单品阈值)',
    `sales_threshold` INT NOT NULL DEFAULT 0 COMMENT '入榜销量阈值',
    `sort_order` INT NOT NULL DEFAULT 0 COMMENT '展示排位',
    `enabled` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '生效标记',
    `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标记(1已删/0未删)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_ops_hot_active` (`deleted`, `enabled`, `mode`, `sort_order`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='首页热销推荐商品与阈值配置';

-- 首页轮播与热销模式全局设置 (策略: A)
CREATE TABLE `operations_home_setting` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `banner_interval_sec` INT NOT NULL DEFAULT 5 COMMENT 'Banner轮播间隔秒数',
    `hot_recommend_mode` VARCHAR(24) NOT NULL DEFAULT 'AUTO' COMMENT '热销推荐模式(AUTO/MANUAL/HYBRID)',
    `default_sales_threshold` INT NOT NULL DEFAULT 10 COMMENT '默认热销入榜阈值',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='首页轮播与热销模式全局设置';

-- 后台待办通知与预警任务中心 (策略: A)
CREATE TABLE `operations_pending_task` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `task_type` VARCHAR(32) NOT NULL COMMENT '待办类型(STOCK_REVIEW/OUTBOUND/AFTERSALE/TICKET/OVERDUE_WARN)',
    `biz_no` VARCHAR(64) NOT NULL COMMENT '关联业务单号',
    `biz_id` BIGINT UNSIGNED NOT NULL COMMENT '关联业务ID',
    `target_role_code` VARCHAR(64) NULL COMMENT '目标处理角色编码',
    `target_unit_id` BIGINT UNSIGNED NULL COMMENT '目标处理仓库/部门ID',
    `title` VARCHAR(200) NOT NULL COMMENT '待办标题',
    `status` VARCHAR(24) NOT NULL DEFAULT 'PENDING' COMMENT '状态(PENDING/DONE/DISMISSED)',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_ops_task_target` (`status`, `target_role_code`, `target_unit_id`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='后台待办通知与预警任务中心';
