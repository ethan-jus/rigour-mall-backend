-- =============================================================================
-- 瑞盖体育商城 · 全系统 MySQL 8.4 正式建库 DDL（共 122 张表）
-- 规范：全库 BIGINT UNSIGNED 主键、DATETIME(6) UTC、严禁跨模块物理外键、UTF8MB4
-- =============================================================================

SET NAMES utf8mb4;
SET time_zone = '+00:00';

-- 模块脚本：01_sys_foundation.sql（共 8 张表）

-- 系统数据字典类型 (策略: B)
CREATE TABLE `sys_dict_type` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `dict_code` VARCHAR(64) NOT NULL COMMENT '字典类型编码',
    `dict_name` VARCHAR(80) NOT NULL COMMENT '字典类型名称',
    `enabled` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '启用标记',
    `remark` VARCHAR(255) NULL COMMENT '备注说明',
    `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标记(1已删/0未删)',
    `active_flag` TINYINT GENERATED ALWAYS AS (IF(deleted = 0, 1, NULL)) VIRTUAL COMMENT '虚拟生成列(未删为1,已删为NULL,用于防软删唯一键冲突)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_sys_dict_type_code` (`dict_code`, `active_flag`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='系统数据字典类型';

-- 系统数据字典项 (策略: B)
CREATE TABLE `sys_dict_item` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `dict_type_id` BIGINT UNSIGNED NOT NULL COMMENT '所属字典类型ID',
    `dict_code` VARCHAR(64) NOT NULL COMMENT '冗余字典类型编码(便于高频查询)',
    `item_code` VARCHAR(64) NOT NULL COMMENT '字典项编码',
    `item_label` VARCHAR(128) NOT NULL COMMENT '字典项展示名称',
    `sort_order` INT NOT NULL DEFAULT 0 COMMENT '排序值(越小越靠前)',
    `ext_json` JSON NULL COMMENT '扩展属性JSON(如标签色/业务参数)',
    `enabled` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '启用标记',
    `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标记(1已删/0未删)',
    `active_flag` TINYINT GENERATED ALWAYS AS (IF(deleted = 0, 1, NULL)) VIRTUAL COMMENT '虚拟生成列(未删为1,已删为NULL,用于防软删唯一键冲突)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_sys_dict_item_code` (`dict_type_id`, `item_code`, `active_flag`),
    KEY `idx_sys_dict_item_query` (`dict_code`, `deleted`, `enabled`, `sort_order`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='系统数据字典项';

-- 系统全局参数配置 (策略: A)
CREATE TABLE `sys_config` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `config_key` VARCHAR(80) NOT NULL COMMENT '参数唯一键',
    `config_value` TEXT NOT NULL COMMENT '参数值',
    `value_type` VARCHAR(24) NOT NULL DEFAULT 'STRING' COMMENT '值类型(STRING/INT/DECIMAL/BOOL/JSON)',
    `config_group` VARCHAR(40) NOT NULL DEFAULT 'DEFAULT' COMMENT '参数分组',
    `description` VARCHAR(255) NULL COMMENT '参数说明',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_sys_config_config_key` (`config_key`),
    KEY `idx_sys_config_group` (`config_group`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='系统全局参数配置';

-- 全国省市区行政区划字典 (策略: A)
CREATE TABLE `sys_region` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `region_code` VARCHAR(12) NOT NULL COMMENT '国标行政区划码',
    `parent_code` VARCHAR(12) NULL COMMENT '上级区划码(省级为NULL)',
    `name` VARCHAR(64) NOT NULL COMMENT '区划名称',
    `level` TINYINT NOT NULL COMMENT '层级(1省/2市/3区县)',
    `sort_order` INT NOT NULL DEFAULT 0 COMMENT '排序值',
    `enabled` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '启用标记',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_sys_region_region_code` (`region_code`),
    KEY `idx_sys_region_parent` (`parent_code`, `enabled`, `sort_order`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='全国省市区行政区划字典';

-- 全系统受控对象存储文件元数据 (策略: A)
CREATE TABLE `sys_file_object` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `file_key` VARCHAR(512) NOT NULL COMMENT '对象存储唯一Key',
    `biz_domain` VARCHAR(48) NOT NULL COMMENT '所属业务域',
    `biz_id` BIGINT UNSIGNED NULL COMMENT '关联业务单据ID',
    `original_name` VARCHAR(200) NOT NULL COMMENT '原始文件名',
    `mime_type` VARCHAR(100) NOT NULL COMMENT '实际校验后的MIME类型',
    `file_size` BIGINT UNSIGNED NOT NULL COMMENT '文件字节大小',
    `sha256` CHAR(64) NULL COMMENT '文件SHA-256摘要',
    `uploader_type` VARCHAR(16) NOT NULL DEFAULT 'STAFF' COMMENT '上传者类型(STAFF/CUSTOMER)',
    `uploader_id` BIGINT UNSIGNED NULL COMMENT '上传者ID',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_sys_file_object_file_key` (`file_key`),
    KEY `idx_sys_file_biz` (`biz_domain`, `biz_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='全系统受控对象存储文件元数据';

-- Excel批量导入任务与错误报告 (策略: A)
CREATE TABLE `sys_import_job` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `job_no` VARCHAR(32) NOT NULL COMMENT '导入任务单号',
    `biz_type` VARCHAR(48) NOT NULL COMMENT '导入业务类型(CLUB/SUPPLIER/CATEGORY/SPU/LISTING/INVENTORY)',
    `source_file_key` VARCHAR(512) NOT NULL COMMENT '上传源Excel文件Key',
    `error_file_key` VARCHAR(512) NULL COMMENT '失败行错误报告文件Key',
    `total_rows` INT NOT NULL DEFAULT 0 COMMENT '总行数',
    `success_rows` INT NOT NULL DEFAULT 0 COMMENT '成功行数',
    `failed_rows` INT NOT NULL DEFAULT 0 COMMENT '失败行数',
    `status` VARCHAR(24) NOT NULL DEFAULT 'PENDING' COMMENT '状态(PENDING/PROCESSING/SUCCEEDED/PARTIAL_FAILED/FAILED)',
    `summary_msg` VARCHAR(500) NULL COMMENT '执行结果摘要',
    `finished_at` DATETIME(6) NULL COMMENT '完成时间(UTC)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_sys_import_job_job_no` (`job_no`),
    KEY `idx_sys_import_biz` (`biz_type`, `status`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Excel批量导入任务与错误报告';

-- 第三方渠道回调验签防重收件箱 (策略: A)
CREATE TABLE `sys_callback_inbox` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `channel` VARCHAR(32) NOT NULL COMMENT '渠道标识(WECHAT_PAY/ESIGN/LOGISTICS等)',
    `event_id` VARCHAR(128) NOT NULL COMMENT '渠道唯一事件/通知ID',
    `biz_no` VARCHAR(64) NULL COMMENT '关联业务单号',
    `raw_payload` MEDIUMTEXT NOT NULL COMMENT '原始回调报文',
    `process_status` VARCHAR(24) NOT NULL DEFAULT 'RECEIVED' COMMENT '处理状态(RECEIVED/PROCESSED/FAILED/IGNORED)',
    `error_msg` VARCHAR(500) NULL COMMENT '失败原因',
    `received_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '接收时间(UTC)',
    `processed_at` DATETIME(6) NULL COMMENT '处理完成时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_sys_inbox_channel_event` (`channel`, `event_id`),
    KEY `idx_sys_inbox_status` (`process_status`, `received_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='第三方渠道回调验签防重收件箱';

-- 同库事务可靠异步事件出箱 (策略: A)
CREATE TABLE `sys_outbox_event` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `event_type` VARCHAR(64) NOT NULL COMMENT '事件类型',
    `aggregate_type` VARCHAR(48) NOT NULL COMMENT '聚合根类型',
    `aggregate_id` BIGINT UNSIGNED NOT NULL COMMENT '聚合根ID',
    `payload_json` MEDIUMTEXT NOT NULL COMMENT '事件载荷JSON',
    `status` VARCHAR(24) NOT NULL DEFAULT 'PENDING' COMMENT '状态(PENDING/SENT/FAILED/DEAD)',
    `retry_count` INT NOT NULL DEFAULT 0 COMMENT '已重试次数',
    `next_retry_at` DATETIME(6) NULL COMMENT '下次重试时间(UTC)',
    `last_error` VARCHAR(500) NULL COMMENT '最近失败原因',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_sys_outbox_poll` (`status`, `next_retry_at`, `id`),
    KEY `idx_sys_outbox_agg` (`aggregate_type`, `aggregate_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='同库事务可靠异步事件出箱';

-- 模块脚本：02_iam_identity.sql（共 10 张表）

-- 后台员工账号 (策略: A/B)
CREATE TABLE `iam_account` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `username` VARCHAR(80) NOT NULL COMMENT '登录账号(永久唯一不复用)',
    `display_name` VARCHAR(80) NOT NULL COMMENT '员工姓名',
    `phone` VARCHAR(24) NULL COMMENT '手机号(支持短信登录,软删释放唯一性)',
    `password_hash` VARCHAR(255) NOT NULL COMMENT 'BCrypt密码摘要',
    `status` VARCHAR(32) NOT NULL DEFAULT 'ENABLED' COMMENT '状态(ENABLED/DISABLED)',
    `credential_version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '凭据版本(变更触发Redis Token立即失效)',
    `failed_attempts` INT NOT NULL DEFAULT 0 COMMENT '连续登录失败次数',
    `locked_until` DATETIME(6) NULL COMMENT '锁定截止时间(UTC)',
    `last_login_at` DATETIME(6) NULL COMMENT '最后登录时间(UTC)',
    `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标记(1已删/0未删)',
    `active_flag` TINYINT GENERATED ALWAYS AS (IF(deleted = 0, 1, NULL)) VIRTUAL COMMENT '虚拟生成列(未删为1,已删为NULL,用于防软删唯一键冲突)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_iam_account_username` (`username`),
    UNIQUE KEY `uk_iam_account_phone_active` (`phone`, `active_flag`),
    KEY `idx_iam_account_status` (`deleted`, `status`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='后台员工账号';

-- 组织部门与仓库授权单元 (策略: A)
CREATE TABLE `iam_unit` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `code` VARCHAR(64) NOT NULL COMMENT '稳定组织/仓库编码',
    `name` VARCHAR(80) NOT NULL COMMENT '组织或仓库名称',
    `kind` VARCHAR(32) NOT NULL COMMENT '类型(DEPARTMENT/WAREHOUSE)',
    `enabled` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '启用标记',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_iam_unit_code` (`code`),
    UNIQUE KEY `uk_iam_unit_name` (`name`),
    KEY `idx_iam_unit_kind` (`kind`, `enabled`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='组织部门与仓库授权单元';

-- 角色定义(6内置+自定义) (策略: B)
CREATE TABLE `iam_role` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `code` VARCHAR(64) NOT NULL COMMENT '角色编码(永久唯一)',
    `name` VARCHAR(80) NOT NULL COMMENT '角色显示名(软删释放唯一性)',
    `builtin` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否内置角色(1内置禁删)',
    `enabled` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '启用标记',
    `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标记(1已删/0未删)',
    `active_flag` TINYINT GENERATED ALWAYS AS (IF(deleted = 0, 1, NULL)) VIRTUAL COMMENT '虚拟生成列(未删为1,已删为NULL,用于防软删唯一键冲突)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_iam_role_code` (`code`),
    UNIQUE KEY `uk_iam_role_name_active` (`name`, `active_flag`),
    KEY `idx_iam_role_enabled` (`deleted`, `enabled`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='角色定义(6内置+自定义)';

-- 页面与按钮权限目录 (策略: A)
CREATE TABLE `iam_permission` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `code` VARCHAR(80) NOT NULL COMMENT '权限标识(如accounts/accounts.export)',
    `name` VARCHAR(80) NOT NULL COMMENT '权限名称',
    `parent_id` BIGINT UNSIGNED NULL COMMENT '按钮所属页面权限ID',
    `view_key` VARCHAR(64) NULL COMMENT '前端路由组件映射标识',
    `scope_kind` VARCHAR(32) NOT NULL DEFAULT 'GLOBAL' COMMENT '数据范围类型(GLOBAL/PERSONAL/ORG/ASSIGNED)',
    `sort_order` INT NOT NULL DEFAULT 0 COMMENT '排序值',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_iam_permission_code` (`code`),
    KEY `idx_iam_perm_parent` (`parent_id`, `sort_order`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='页面与按钮权限目录';

-- 后台动态导航菜单 (策略: B)
CREATE TABLE `iam_menu` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `parent_id` BIGINT UNSIGNED NULL COMMENT '上级目录菜单ID',
    `title` VARCHAR(80) NOT NULL COMMENT '菜单显示标题',
    `icon` VARCHAR(32) NOT NULL DEFAULT '' COMMENT '菜单图标标识',
    `permission_id` BIGINT UNSIGNED NULL COMMENT '绑定入口权限ID',
    `route_path` VARCHAR(160) NULL COMMENT '前端路由路径(软删释放唯一性)',
    `source_type` VARCHAR(32) NOT NULL DEFAULT 'STATIC' COMMENT '菜单来源(STATIC/WAREHOUSES)',
    `sort_order` INT NOT NULL DEFAULT 0 COMMENT '排序值',
    `enabled` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '启用标记',
    `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标记(1已删/0未删)',
    `active_flag` TINYINT GENERATED ALWAYS AS (IF(deleted = 0, 1, NULL)) VIRTUAL COMMENT '虚拟生成列(未删为1,已删为NULL,用于防软删唯一键冲突)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_iam_menu_route_active` (`route_path`, `active_flag`),
    KEY `idx_iam_menu_parent` (`deleted`, `parent_id`, `sort_order`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='后台动态导航菜单';

-- 员工-角色关联表 (策略: C)
CREATE TABLE `iam_account_role` (
    `account_id` BIGINT UNSIGNED NOT NULL COMMENT '员工账号ID',
    `role_id` BIGINT UNSIGNED NOT NULL COMMENT '角色ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    PRIMARY KEY (`account_id`, `role_id`),
    KEY `idx_iam_acc_role_role` (`role_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='员工-角色关联表';

-- 员工-组织/仓库归属关联表 (策略: C)
CREATE TABLE `iam_account_unit` (
    `account_id` BIGINT UNSIGNED NOT NULL COMMENT '员工账号ID',
    `unit_id` BIGINT UNSIGNED NOT NULL COMMENT '组织/仓库单元ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    PRIMARY KEY (`account_id`, `unit_id`),
    KEY `idx_iam_acc_unit_unit` (`unit_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='员工-组织/仓库归属关联表';

-- 角色权限与数据范围授权表 (策略: C)
CREATE TABLE `iam_role_grant` (
    `role_id` BIGINT UNSIGNED NOT NULL COMMENT '角色ID',
    `permission_id` BIGINT UNSIGNED NOT NULL COMMENT '权限项ID',
    `data_scope` VARCHAR(32) NOT NULL COMMENT '数据范围(SELF/UNIT/ALL)',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    PRIMARY KEY (`role_id`, `permission_id`),
    KEY `idx_iam_grant_perm` (`permission_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='角色权限与数据范围授权表';

-- 系统操作审计日志(只追加) (策略: A)
CREATE TABLE `iam_audit` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `actor_id` BIGINT UNSIGNED NULL COMMENT '操作人员工ID',
    `actor_name` VARCHAR(80) NOT NULL COMMENT '操作人姓名快照',
    `roles_snapshot` VARCHAR(500) NOT NULL COMMENT '操作当时角色快照',
    `area` VARCHAR(48) NOT NULL COMMENT '操作功能区域',
    `action_name` VARCHAR(80) NOT NULL COMMENT '操作动作名称',
    `target` VARCHAR(180) NOT NULL COMMENT '操作目标摘要',
    `result` VARCHAR(16) NOT NULL COMMENT '执行结果(SUCCESS/FAILURE)',
    `client_ip` VARCHAR(64) NOT NULL COMMENT '客户端来源IP',
    `details` TEXT NULL COMMENT '变更前后详情(脱敏)',
    `occurred_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '发生时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_iam_audit_time` (`occurred_at`, `id`),
    KEY `idx_iam_audit_actor` (`actor_id`, `occurred_at`, `id`),
    KEY `idx_iam_audit_area` (`area`, `occurred_at`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='系统操作审计日志(只追加)';

-- 审计日志当时归属组织快照 (策略: A)
CREATE TABLE `iam_audit_unit` (
    `audit_id` BIGINT UNSIGNED NOT NULL COMMENT '审计日志ID',
    `unit_id` BIGINT UNSIGNED NOT NULL COMMENT '组织/仓库单元ID',
    PRIMARY KEY (`audit_id`, `unit_id`),
    KEY `idx_iam_audit_unit_unit` (`unit_id`, `audit_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='审计日志当时归属组织快照';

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

-- 模块脚本：04_support.sql（共 5 张表）

-- 客服常见问题知识库FAQ (策略: B)
CREATE TABLE `support_faq` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `faq_type` VARCHAR(32) NOT NULL DEFAULT 'NORMAL' COMMENT '类型(NORMAL普通/QUICK快捷)',
    `category` VARCHAR(40) NOT NULL COMMENT '问题分类',
    `question` VARCHAR(200) NOT NULL COMMENT '问题标题',
    `answer` TEXT NOT NULL COMMENT '回答正文',
    `sort_order` INT NOT NULL DEFAULT 0 COMMENT '排序值',
    `enabled` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '启用标记',
    `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标记(1已删/0未删)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_support_faq_published` (`deleted`, `enabled`, `faq_type`, `sort_order`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='客服常见问题知识库FAQ';

-- 客服工单主表 (策略: A)
CREATE TABLE `support_ticket` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `ticket_no` VARCHAR(32) NOT NULL COMMENT '工单编号',
    `user_id` BIGINT UNSIGNED NOT NULL COMMENT '提交用户ID(逻辑引用identity_user.id)',
    `club_id` BIGINT UNSIGNED NULL COMMENT '所属俱乐部ID(逻辑引用customer_club.id)',
    `order_id` BIGINT UNSIGNED NULL COMMENT '关联订单ID(逻辑引用trade_order.id)',
    `category` VARCHAR(40) NOT NULL COMMENT '工单分类',
    `priority` VARCHAR(16) NOT NULL DEFAULT 'NORMAL' COMMENT '优先级(LOW/NORMAL/HIGH/URGENT)',
    `subject` VARCHAR(200) NOT NULL COMMENT '工单标题',
    `status` VARCHAR(32) NOT NULL DEFAULT 'OPEN' COMMENT '状态(OPEN/IN_PROGRESS/PENDING_CONFIRM/RESOLVED/CLOSED)',
    `assignee_id` BIGINT UNSIGNED NULL COMMENT '受理客服员工ID(逻辑引用iam_account.id)',
    `resolution_summary` TEXT NULL COMMENT '处理结果摘要',
    `resolved_at` DATETIME(6) NULL COMMENT '解决时间(UTC)',
    `closed_at` DATETIME(6) NULL COMMENT '关闭时间(UTC)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_support_ticket_ticket_no` (`ticket_no`),
    KEY `idx_support_ticket_user` (`user_id`, `status`, `id`),
    KEY `idx_support_ticket_assignee` (`assignee_id`, `status`, `id`),
    KEY `idx_support_ticket_status` (`status`, `priority`, `updated_at`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='客服工单主表';

-- 客服工单消息与内部备注(只追加) (策略: A)
CREATE TABLE `support_ticket_message` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `ticket_id` BIGINT UNSIGNED NOT NULL COMMENT '所属工单ID',
    `sender_type` VARCHAR(16) NOT NULL COMMENT '发送方(CUSTOMER/STAFF/SYSTEM)',
    `sender_id` BIGINT UNSIGNED NOT NULL COMMENT '发送人ID',
    `sender_name` VARCHAR(80) NOT NULL COMMENT '发送人姓名快照',
    `visibility` VARCHAR(16) NOT NULL DEFAULT 'PUBLIC' COMMENT '可见性(PUBLIC客户可见/INTERNAL仅客服内部备注)',
    `content` TEXT NOT NULL COMMENT '消息正文',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_ticket_msg_ticket` (`ticket_id`, `visibility`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='客服工单消息与内部备注(只追加)';

-- 工单消息附件 (策略: A)
CREATE TABLE `support_ticket_attachment` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `ticket_id` BIGINT UNSIGNED NOT NULL COMMENT '工单ID',
    `message_id` BIGINT UNSIGNED NOT NULL COMMENT '消息ID',
    `file_name` VARCHAR(200) NOT NULL COMMENT '原始文件名',
    `file_key` VARCHAR(512) NOT NULL COMMENT '受控文件Key',
    `mime_type` VARCHAR(100) NOT NULL COMMENT 'MIME类型',
    `file_size` BIGINT UNSIGNED NOT NULL COMMENT '文件字节数',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_ticket_attach_msg` (`ticket_id`, `message_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='工单消息附件';

-- 客服接待与服务全局配置 (策略: A)
CREATE TABLE `support_setting` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `service_hours` VARCHAR(120) NOT NULL COMMENT '人工服务时段说明',
    `hotline_phone` VARCHAR(32) NULL COMMENT '客服热线电话',
    `wechat_contact` VARCHAR(64) NULL COMMENT '客服微信号',
    `welcome_message` VARCHAR(500) NULL COMMENT '默认欢迎语',
    `quick_faq_limit` INT NOT NULL DEFAULT 3 COMMENT '快捷FAQ上限数量',
    `auto_close_hours` INT NOT NULL DEFAULT 72 COMMENT '待客户确认自动关闭小时数',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='客服接待与服务全局配置';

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

-- 模块脚本：08_credit_contract.sql（共 8 张表）

-- 账期档位配置 (策略: A)
CREATE TABLE `credit_payment_term_option` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `term_code` VARCHAR(32) NOT NULL COMMENT '档位编码(如NET30/NET60)',
    `term_name` VARCHAR(64) NOT NULL COMMENT '档位名称',
    `credit_days` INT NOT NULL COMMENT '账期自然天数',
    `enabled` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '启用标记',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_credit_payment_term_option_term_code` (`term_code`),
    KEY `idx_credit_term_enabled` (`enabled`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='账期档位配置';

-- 账期风控与预警策略版本 (策略: A)
CREATE TABLE `credit_risk_policy` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `policy_version` VARCHAR(32) NOT NULL COMMENT '策略版本号',
    `warn_before_days` INT NOT NULL DEFAULT 3 COMMENT '到期前提前预警天数',
    `overdue_freeze_days` INT NOT NULL DEFAULT 7 COMMENT '逾期超N天自动冻结账期资格',
    `default_club_limit` DECIMAL(18,2) NOT NULL DEFAULT 50000.00 COMMENT '默认俱乐部授信额度',
    `status` VARCHAR(32) NOT NULL DEFAULT 'ACTIVE' COMMENT '状态(DRAFT/ACTIVE/RETIRED)',
    `effective_at` DATETIME(6) NOT NULL COMMENT '生效时间(UTC)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_credit_risk_policy_policy_version` (`policy_version`),
    KEY `idx_credit_policy_status` (`status`, `effective_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='账期风控与预警策略版本';

-- 俱乐部账期授信额度账户 (策略: A)
CREATE TABLE `credit_account` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `club_id` BIGINT UNSIGNED NOT NULL COMMENT '逻辑引用customer_club.id',
    `credit_limit` DECIMAL(18,2) NOT NULL DEFAULT 0.00 COMMENT '授信总额度',
    `used_amount` DECIMAL(18,2) NOT NULL DEFAULT 0.00 COMMENT '已占用金额',
    `frozen_amount` DECIMAL(18,2) NOT NULL DEFAULT 0.00 COMMENT '冻结金额',
    `status` VARCHAR(32) NOT NULL DEFAULT 'ACTIVE' COMMENT '状态(ACTIVE/FROZEN/CLOSED)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_credit_account_club_id` (`club_id`),
    KEY `idx_credit_acc_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='俱乐部账期授信额度账户';

-- 订单账期额度占用记录 (策略: A)
CREATE TABLE `credit_reservation` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `account_id` BIGINT UNSIGNED NOT NULL COMMENT '账期账户ID',
    `order_id` BIGINT UNSIGNED NOT NULL COMMENT '逻辑引用trade_order.id',
    `reserved_amount` DECIMAL(18,2) NOT NULL COMMENT '当前占用金额',
    `released_amount` DECIMAL(18,2) NOT NULL DEFAULT 0.00 COMMENT '已释放金额',
    `status` VARCHAR(32) NOT NULL DEFAULT 'RESERVED' COMMENT '状态(RESERVED/PARTIAL_RELEASED/RELEASED)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_credit_reservation_order_id` (`order_id`),
    KEY `idx_credit_res_acc` (`account_id`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='订单账期额度占用记录';

-- 账期额度变动流水(只追加) (策略: A)
CREATE TABLE `credit_movement` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `account_id` BIGINT UNSIGNED NOT NULL COMMENT '账期账户ID',
    `order_id` BIGINT UNSIGNED NULL COMMENT '关联订单ID',
    `biz_type` VARCHAR(32) NOT NULL COMMENT '业务类型(RESERVE/RELEASE/REPAY/LIMIT_ADJUST)',
    `biz_no` VARCHAR(64) NOT NULL COMMENT '防重业务单号',
    `delta_amount` DECIMAL(18,2) NOT NULL COMMENT '额度占用变动额',
    `after_used_amount` DECIMAL(18,2) NOT NULL COMMENT '变动后已用余额',
    `occurred_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '发生时间(UTC)',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_credit_move_idem` (`biz_type`, `biz_no`),
    KEY `idx_credit_move_acc` (`account_id`, `occurred_at`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='账期额度变动流水(只追加)';

-- 账期到期预警与催款去重记录 (策略: A)
CREATE TABLE `credit_repayment_reminder` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `club_id` BIGINT UNSIGNED NOT NULL COMMENT '俱乐部ID',
    `order_id` BIGINT UNSIGNED NOT NULL COMMENT '订单ID',
    `remind_node` VARCHAR(32) NOT NULL COMMENT '提醒节点(BEFORE_3D/DUE_DAY/OVERDUE_1D等)',
    `due_date` DATE NOT NULL COMMENT '到期日期',
    `unpaid_amount` DECIMAL(18,2) NOT NULL COMMENT '当时未付金额',
    `channel` VARCHAR(24) NOT NULL DEFAULT 'MINI_INBOX' COMMENT '发送渠道(MINI_INBOX/SMS)',
    `status` VARCHAR(24) NOT NULL DEFAULT 'SENT' COMMENT '状态(PENDING/SENT/FAILED)',
    `sent_at` DATETIME(6) NULL COMMENT '发送时间(UTC)',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_credit_remind_dedup` (`order_id`, `remind_node`),
    KEY `idx_credit_remind_club` (`club_id`, `due_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='账期到期预警与催款去重记录';

-- 电子合同模板与电子章版本 (策略: A)
CREATE TABLE `contract_template_version` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `template_code` VARCHAR(64) NOT NULL COMMENT '模板编码',
    `version_no` INT NOT NULL COMMENT '版本号(1起递增)',
    `title` VARCHAR(160) NOT NULL COMMENT '合同标题',
    `content_html` MEDIUMTEXT NOT NULL COMMENT '合同正文模板',
    `seal_image_key` VARCHAR(512) NULL COMMENT '企业电子章PNG对象存储Key',
    `status` VARCHAR(32) NOT NULL DEFAULT 'DRAFT' COMMENT '状态(DRAFT/ACTIVE/RETIRED)',
    `activated_at` DATETIME(6) NULL COMMENT '生效时间(UTC)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_contract_tpl_ver` (`template_code`, `version_no`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='电子合同模板与电子章版本';

-- 订单冻结电子合同与签署记录 (策略: A)
CREATE TABLE `contract_order_agreement` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `contract_no` VARCHAR(32) NOT NULL COMMENT '合同编号',
    `order_id` BIGINT UNSIGNED NOT NULL COMMENT '逻辑引用trade_order.id',
    `club_id` BIGINT UNSIGNED NOT NULL COMMENT '采购俱乐部ID',
    `template_version_id` BIGINT UNSIGNED NOT NULL COMMENT '关联生效模板版本ID',
    `signer_name` VARCHAR(80) NULL COMMENT '签署人姓名',
    `signer_user_id` BIGINT UNSIGNED NULL COMMENT '签署人商城用户ID',
    `sign_mode` VARCHAR(24) NOT NULL DEFAULT 'HANDWRITING' COMMENT '签署方式(HANDWRITING手写签/ESIGN三方电签)',
    `signature_image_key` VARCHAR(512) NULL COMMENT '手写签名图片Key',
    `signed_pdf_key` VARCHAR(512) NULL COMMENT '最终冻结PDF合同文件Key',
    `contract_amount` DECIMAL(18,2) NOT NULL COMMENT '合同冻结金额',
    `credit_days` INT NOT NULL COMMENT '合同账期天数',
    `due_date` DATE NULL COMMENT '末批签收起算整单到期日',
    `status` VARCHAR(32) NOT NULL DEFAULT 'PENDING_SIGN' COMMENT '状态(PENDING_SIGN/SIGNED/VOID)',
    `signed_at` DATETIME(6) NULL COMMENT '签署生效时间(UTC)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_contract_order_agreement_contract_no` (`contract_no`),
    UNIQUE KEY `uk_contract_order_agreement_order_id` (`order_id`),
    KEY `idx_contract_club` (`club_id`, `status`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='订单冻结电子合同与签署记录';

-- 模块脚本：09_finance.sql（共 18 张表）

-- 在线支付渠道流水与幂等记录 (策略: A)
CREATE TABLE `finance_payment_txn` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `txn_no` VARCHAR(32) NOT NULL COMMENT '商户支付流水号',
    `idempotency_key` VARCHAR(64) NULL COMMENT '发起支付幂等键',
    `biz_type` VARCHAR(24) NOT NULL DEFAULT 'SALES_ORDER' COMMENT '业务类型(SALES_ORDER商城单/HAWK_RENEWAL鹰眼续约)',
    `order_id` BIGINT UNSIGNED NOT NULL COMMENT '关联业务订单ID',
    `price_version_id` BIGINT UNSIGNED NULL COMMENT '绑定报价版本ID',
    `channel` VARCHAR(24) NOT NULL COMMENT '支付渠道(WECHAT/ALIPAY/BANK_TRANSFER)',
    `channel_txn_no` VARCHAR(128) NULL COMMENT '第三方渠道流水号',
    `currency` VARCHAR(8) NOT NULL DEFAULT 'CNY' COMMENT '币种',
    `amount` DECIMAL(18,2) NOT NULL COMMENT '支付金额',
    `status` VARCHAR(32) NOT NULL DEFAULT 'PENDING' COMMENT '状态(PENDING/SUCCEEDED/CLOSED/FAILED/RECONCILE_NEEDED)',
    `paid_at` DATETIME(6) NULL COMMENT '渠道到账时间(UTC)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_finance_payment_txn_txn_no` (`txn_no`),
    UNIQUE KEY `uk_finance_payment_txn_idempotency_key` (`idempotency_key`),
    UNIQUE KEY `uk_pay_channel_txn` (`channel`, `channel_txn_no`),
    KEY `idx_pay_order` (`biz_type`, `order_id`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='在线支付渠道流水与幂等记录';

-- 在线原路退款渠道流水 (策略: A)
CREATE TABLE `finance_refund_txn` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `refund_no` VARCHAR(32) NOT NULL COMMENT '商户退款单号',
    `idempotency_key` VARCHAR(64) NULL COMMENT '退款幂等键',
    `payment_txn_id` BIGINT UNSIGNED NOT NULL COMMENT '原正向支付流水ID',
    `order_id` BIGINT UNSIGNED NOT NULL COMMENT '关联订单ID',
    `aftersale_id` BIGINT UNSIGNED NULL COMMENT '关联售后单ID(错额退款可空)',
    `channel` VARCHAR(24) NOT NULL COMMENT '退款渠道',
    `channel_refund_no` VARCHAR(128) NULL COMMENT '第三方渠道退款单号',
    `currency` VARCHAR(8) NOT NULL DEFAULT 'CNY' COMMENT '币种',
    `refund_amount` DECIMAL(18,2) NOT NULL COMMENT '退款金额',
    `reason` VARCHAR(255) NULL COMMENT '退款原因',
    `status` VARCHAR(32) NOT NULL DEFAULT 'PENDING' COMMENT '状态(PENDING/SUCCEEDED/FAILED)',
    `refunded_at` DATETIME(6) NULL COMMENT '退款到账时间(UTC)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_finance_refund_txn_refund_no` (`refund_no`),
    UNIQUE KEY `uk_finance_refund_txn_idempotency_key` (`idempotency_key`),
    UNIQUE KEY `uk_refund_channel_no` (`channel`, `channel_refund_no`),
    KEY `idx_refund_order` (`order_id`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='在线原路退款渠道流水';

-- 客户订单应收账款主单 (策略: A)
CREATE TABLE `finance_receivable` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `receivable_no` VARCHAR(32) NOT NULL COMMENT '应收单号',
    `order_id` BIGINT UNSIGNED NOT NULL COMMENT '逻辑引用trade_order.id',
    `club_id` BIGINT UNSIGNED NULL COMMENT '采购俱乐部ID',
    `receivable_amount` DECIMAL(18,2) NOT NULL COMMENT '原始应收金额',
    `adjusted_amount` DECIMAL(18,2) NOT NULL DEFAULT 0.00 COMMENT '售后/少交累计调减金额',
    `received_amount` DECIMAL(18,2) NOT NULL DEFAULT 0.00 COMMENT '已核销实收金额',
    `due_date` DATE NULL COMMENT '应收到期日',
    `status` VARCHAR(32) NOT NULL DEFAULT 'OPEN' COMMENT '状态(OPEN/PARTIAL_PAID/PAID/CLOSED)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_finance_receivable_receivable_no` (`receivable_no`),
    UNIQUE KEY `uk_finance_receivable_order_id` (`order_id`),
    KEY `idx_receivable_club` (`club_id`, `status`, `due_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='客户订单应收账款主单';

-- 应收分批到期明细 (策略: A)
CREATE TABLE `finance_receivable_part` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `receivable_id` BIGINT UNSIGNED NOT NULL COMMENT '应收主单ID',
    `acceptance_id` BIGINT UNSIGNED NULL COMMENT '关联客户签收批次ID',
    `part_amount` DECIMAL(18,2) NOT NULL COMMENT '本批应收金额',
    `paid_amount` DECIMAL(18,2) NOT NULL DEFAULT 0.00 COMMENT '本批已付金额',
    `due_date` DATE NOT NULL COMMENT '本批到期日',
    `status` VARCHAR(32) NOT NULL DEFAULT 'OPEN' COMMENT '状态(OPEN/PAID/CLOSED)',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_recv_part_recv` (`receivable_id`, `due_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='应收分批到期明细';

-- 财务收款单(线上/线下打款) (策略: A)
CREATE TABLE `finance_receipt` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `receipt_no` VARCHAR(32) NOT NULL COMMENT '收款单号',
    `club_id` BIGINT UNSIGNED NULL COMMENT '付款俱乐部ID',
    `pay_channel` VARCHAR(24) NOT NULL COMMENT '收款方式(WECHAT/BANK_TRANSFER/CASH)',
    `bank_serial_no` VARCHAR(128) NULL COMMENT '银行/财务流水号',
    `amount` DECIMAL(18,2) NOT NULL COMMENT '实收金额',
    `unallocated_amount` DECIMAL(18,2) NOT NULL COMMENT '待核销余额',
    `status` VARCHAR(32) NOT NULL DEFAULT 'CONFIRMED' COMMENT '状态(CONFIRMED/REVERSED)',
    `received_at` DATETIME(6) NOT NULL COMMENT '到账时间(UTC)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_finance_receipt_receipt_no` (`receipt_no`),
    KEY `idx_receipt_club` (`club_id`, `received_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='财务收款单(线上/线下打款)';

-- 收款核销分配与全额冲回记录 (策略: A)
CREATE TABLE `finance_receipt_allocation` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `receipt_id` BIGINT UNSIGNED NOT NULL COMMENT '收款单ID',
    `receivable_id` BIGINT UNSIGNED NOT NULL COMMENT '应收单ID',
    `allocated_amount` DECIMAL(18,2) NOT NULL COMMENT '本次核销金额(冲回为负)',
    `alloc_type` VARCHAR(24) NOT NULL DEFAULT 'ALLOCATE' COMMENT '类型(ALLOCATE正向核销/REVERSE全额冲回)',
    `reversed_from_id` BIGINT UNSIGNED NULL COMMENT '被冲回的原正向分配ID(至多冲回一次)',
    `allocated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '核销时间(UTC)',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_finance_receipt_allocation_reversed_from_id` (`reversed_from_id`),
    KEY `idx_alloc_receipt` (`receipt_id`),
    KEY `idx_alloc_recv` (`receivable_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='收款核销分配与全额冲回记录';

-- 财务收款凭证附件 (策略: A)
CREATE TABLE `finance_receipt_attachment` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `receipt_id` BIGINT UNSIGNED NOT NULL COMMENT '收款单ID',
    `file_name` VARCHAR(200) NOT NULL COMMENT '原始文件名',
    `file_key` VARCHAR(512) NOT NULL COMMENT '受控凭证Key',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_rcpt_attach_rcpt` (`receipt_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='财务收款凭证附件';

-- 售后财务调减应收与退款记录 (策略: A)
CREATE TABLE `finance_after_sale_adjustment` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `aftersale_id` BIGINT UNSIGNED NOT NULL COMMENT '逻辑引用aftersale_request.id',
    `order_id` BIGINT UNSIGNED NOT NULL COMMENT '逻辑引用trade_order.id',
    `receivable_id` BIGINT UNSIGNED NULL COMMENT '应收单ID',
    `adjust_type` VARCHAR(32) NOT NULL COMMENT '处理方式(REDUCE_RECEIVABLE调减应收/REFUND_CASH原路退款)',
    `amount` DECIMAL(18,2) NOT NULL COMMENT '处理金额',
    `refund_txn_id` BIGINT UNSIGNED NULL COMMENT '关联退款流水ID',
    `status` VARCHAR(32) NOT NULL DEFAULT 'PENDING' COMMENT '状态(PENDING/COMPLETED)',
    `processed_at` DATETIME(6) NULL COMMENT '完成时间(UTC)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_afs_adj_afs` (`aftersale_id`),
    KEY `idx_afs_adj_order` (`order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='售后财务调减应收与退款记录';

-- 供应商应付账款主单 (策略: A)
CREATE TABLE `finance_supplier_payable` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `payable_no` VARCHAR(32) NOT NULL COMMENT '应付单号',
    `supplier_id` BIGINT UNSIGNED NOT NULL COMMENT '逻辑引用supply_supplier.id',
    `purchase_receipt_id` BIGINT UNSIGNED NULL COMMENT '逻辑引用supply_purchase_receipt.id',
    `payable_amount` DECIMAL(18,2) NOT NULL COMMENT '应付总额',
    `paid_amount` DECIMAL(18,2) NOT NULL DEFAULT 0.00 COMMENT '已付金额',
    `due_date` DATE NULL COMMENT '应付到期日',
    `status` VARCHAR(32) NOT NULL DEFAULT 'OPEN' COMMENT '状态(OPEN/PARTIAL_PAID/PAID/CLOSED)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_finance_supplier_payable_payable_no` (`payable_no`),
    KEY `idx_payable_supplier` (`supplier_id`, `status`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='供应商应付账款主单';

-- 供应商付款记录 (策略: A)
CREATE TABLE `finance_supplier_payment` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `payment_no` VARCHAR(32) NOT NULL COMMENT '付款单号',
    `payable_id` BIGINT UNSIGNED NOT NULL COMMENT '应付主单ID',
    `supplier_id` BIGINT UNSIGNED NOT NULL COMMENT '供应商ID',
    `amount` DECIMAL(18,2) NOT NULL COMMENT '本次付款金额',
    `bank_serial_no` VARCHAR(128) NULL COMMENT '银行打款流水号',
    `operator_id` BIGINT UNSIGNED NOT NULL COMMENT '财务经办员工ID',
    `paid_at` DATETIME(6) NOT NULL COMMENT '付款时间(UTC)',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_finance_supplier_payment_payment_no` (`payment_no`),
    KEY `idx_sup_pay_payable` (`payable_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='供应商付款记录';

-- 供应商付款凭证附件 (策略: A)
CREATE TABLE `finance_supplier_payment_voucher` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `payment_id` BIGINT UNSIGNED NOT NULL COMMENT '供应商付款ID',
    `file_name` VARCHAR(200) NOT NULL COMMENT '原始文件名',
    `file_key` VARCHAR(512) NOT NULL COMMENT '受控凭证Key',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_sup_voucher_pay` (`payment_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='供应商付款凭证附件';

-- 供应商进项发票原件记录 (策略: A)
CREATE TABLE `finance_supplier_invoice` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `payable_id` BIGINT UNSIGNED NOT NULL COMMENT '应付主单ID',
    `supplier_id` BIGINT UNSIGNED NOT NULL COMMENT '供应商ID',
    `invoice_no` VARCHAR(64) NOT NULL COMMENT '进项发票号码',
    `invoice_amount` DECIMAL(18,2) NOT NULL COMMENT '发票金额',
    `file_key` VARCHAR(512) NOT NULL COMMENT '发票图片/PDF文件Key',
    `status` VARCHAR(32) NOT NULL DEFAULT 'UPLOADED' COMMENT '状态(UPLOADED/VERIFIED)',
    `uploaded_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '上传时间(UTC)',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_sup_inv_payable` (`payable_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='供应商进项发票原件记录';

-- 客户销项发票开票申请主单 (策略: A)
CREATE TABLE `finance_invoice_request` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `request_no` VARCHAR(32) NOT NULL COMMENT '开票申请单号',
    `user_id` BIGINT UNSIGNED NOT NULL COMMENT '申请用户ID',
    `club_id` BIGINT UNSIGNED NULL COMMENT '俱乐部ID(个人单可空)',
    `invoice_type` VARCHAR(24) NOT NULL COMMENT '票种(VAT_NORMAL普票/VAT_SPECIAL专票)',
    `title` VARCHAR(128) NOT NULL COMMENT '发票抬头',
    `tax_no` VARCHAR(64) NULL COMMENT '纳税人识别号',
    `receive_email` VARCHAR(128) NULL COMMENT '电子票接收邮箱',
    `total_amount` DECIMAL(18,2) NOT NULL COMMENT '申请开票总额',
    `status` VARCHAR(32) NOT NULL DEFAULT 'PENDING' COMMENT '状态(PENDING/NEED_SUPPLEMENT/ISSUED/REJECTED/CANCELLED)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_finance_invoice_request_request_no` (`request_no`),
    KEY `idx_inv_req_club` (`club_id`, `status`, `id`),
    KEY `idx_inv_req_user` (`user_id`, `status`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='客户销项发票开票申请主单';

-- 开票申请办理与退补资料日志(只追加) (策略: A)
CREATE TABLE `finance_invoice_request_event` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `request_id` BIGINT UNSIGNED NOT NULL COMMENT '开票申请ID',
    `event_type` VARCHAR(32) NOT NULL COMMENT '事件(SUBMIT/RETURN_FOR_INFO/RESUBMIT/ISSUE/REJECT/CANCEL)',
    `operator_id` BIGINT UNSIGNED NULL COMMENT '经办人ID',
    `remark` VARCHAR(500) NULL COMMENT '审批/退补说明',
    `occurred_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '发生时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_inv_req_ev_req` (`request_id`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='开票申请办理与退补资料日志(只追加)';

-- 开票申请关联订单及占用额 (策略: A)
CREATE TABLE `finance_invoice_order` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `request_id` BIGINT UNSIGNED NOT NULL COMMENT '开票申请ID',
    `order_id` BIGINT UNSIGNED NOT NULL COMMENT '逻辑引用trade_order.id',
    `applied_amount` DECIMAL(18,2) NOT NULL COMMENT '本单申请占用开票额',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_inv_req_ord` (`request_id`, `order_id`),
    KEY `idx_inv_ord_order` (`order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='开票申请关联订单及占用额';

-- 已开具销项蓝字与红字发票 (策略: A)
CREATE TABLE `finance_invoice_document` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `request_id` BIGINT UNSIGNED NOT NULL COMMENT '开票申请ID',
    `doc_type` VARCHAR(16) NOT NULL DEFAULT 'BLUE' COMMENT '票据方向(BLUE蓝字/RED红字冲销)',
    `invoice_no` VARCHAR(64) NOT NULL COMMENT '正式发票号码',
    `amount` DECIMAL(18,2) NOT NULL COMMENT '票面含税金额',
    `red_for_doc_id` BIGINT UNSIGNED NULL COMMENT '被红冲的原蓝字票ID',
    `status` VARCHAR(32) NOT NULL DEFAULT 'ISSUED' COMMENT '状态(ISSUED/RED_REVERSED)',
    `issued_at` DATETIME(6) NOT NULL COMMENT '开票时间(UTC)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_finance_invoice_document_invoice_no` (`invoice_no`),
    KEY `idx_inv_doc_req` (`request_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='已开具销项蓝字与红字发票';

-- 销项发票金额逐单分摊明细 (策略: A)
CREATE TABLE `finance_invoice_document_order` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `document_id` BIGINT UNSIGNED NOT NULL COMMENT '发票ID',
    `order_id` BIGINT UNSIGNED NOT NULL COMMENT '订单ID',
    `allocated_amount` DECIMAL(18,2) NOT NULL COMMENT '分摊到本单的开票额',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_inv_doc_ord_doc` (`document_id`),
    KEY `idx_inv_doc_ord_order` (`order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='销项发票金额逐单分摊明细';

-- 销项发票原件PDF/图片版本 (策略: A)
CREATE TABLE `finance_invoice_file_version` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `document_id` BIGINT UNSIGNED NOT NULL COMMENT '发票ID',
    `version_no` INT NOT NULL DEFAULT 1 COMMENT '文件版本号',
    `file_name` VARCHAR(200) NOT NULL COMMENT '原始文件名',
    `file_key` VARCHAR(512) NOT NULL COMMENT '受控文件Key',
    `is_current` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否当前有效原件',
    `uploaded_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '上传时间(UTC)',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_inv_file_doc` (`document_id`, `is_current`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='销项发票原件PDF/图片版本';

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

-- 模块脚本：11_hawk.sql（共 4 张表）

-- 商城俱乐部与鹰眼平台外部ID映射 (策略: A)
CREATE TABLE `hawk_club_mapping` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `club_id` BIGINT UNSIGNED NOT NULL COMMENT '商城俱乐部ID',
    `hawk_external_club_id` VARCHAR(64) NOT NULL COMMENT '鹰眼系统外部俱乐部ID',
    `verified` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否经人工/接口核验',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_hawk_club_mapping_club_id` (`club_id`),
    UNIQUE KEY `uk_hawk_club_mapping_hawk_external_club_id` (`hawk_external_club_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='商城俱乐部与鹰眼平台外部ID映射';

-- 俱乐部鹰眼设备绑定与服务期 (策略: A)
CREATE TABLE `hawk_device_binding` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `device_sn` VARCHAR(64) NOT NULL COMMENT '设备唯一序列号SN',
    `club_id` BIGINT UNSIGNED NOT NULL COMMENT '所属商城俱乐部ID',
    `device_model` VARCHAR(64) NULL COMMENT '设备型号',
    `status` VARCHAR(32) NOT NULL DEFAULT 'ACTIVE' COMMENT '状态(ACTIVE/EXPIRED/REPAIRING/UNBOUND)',
    `service_expire_date` DATE NULL COMMENT '服务期到期日',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_hawk_device_binding_device_sn` (`device_sn`),
    KEY `idx_hawk_dev_club` (`club_id`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='俱乐部鹰眼设备绑定与服务期';

-- 鹰眼设备续约订单 (策略: A)
CREATE TABLE `hawk_renewal_order` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `renewal_no` VARCHAR(32) NOT NULL COMMENT '续约业务单号',
    `device_id` BIGINT UNSIGNED NOT NULL COMMENT '设备绑定ID',
    `club_id` BIGINT UNSIGNED NOT NULL COMMENT '俱乐部ID',
    `user_id` BIGINT UNSIGNED NOT NULL COMMENT '下单用户ID',
    `renew_months` INT NOT NULL COMMENT '续约月数',
    `payable_amount` DECIMAL(18,2) NOT NULL COMMENT '应付金额',
    `status` VARCHAR(32) NOT NULL DEFAULT 'PENDING_PAY' COMMENT '状态(PENDING_PAY/PAID/EXTENDED/CANCELLED)',
    `paid_at` DATETIME(6) NULL COMMENT '支付完成时间(UTC)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_hawk_renewal_order_renewal_no` (`renewal_no`),
    KEY `idx_hawk_renew_club` (`club_id`, `status`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='鹰眼设备续约订单';

-- 鹰眼设备报修售后工单 (策略: A)
CREATE TABLE `hawk_device_aftersale` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `ticket_no` VARCHAR(32) NOT NULL COMMENT '设备报修单号',
    `device_id` BIGINT UNSIGNED NOT NULL COMMENT '设备绑定ID',
    `club_id` BIGINT UNSIGNED NOT NULL COMMENT '俱乐部ID',
    `user_id` BIGINT UNSIGNED NOT NULL COMMENT '报修用户ID',
    `fault_desc` VARCHAR(500) NOT NULL COMMENT '故障描述',
    `photo_keys_json` JSON NULL COMMENT '故障照片Key列表',
    `status` VARCHAR(32) NOT NULL DEFAULT 'OPEN' COMMENT '状态(OPEN/PROCESSING/PENDING_CONFIRM/RESOLVED)',
    `resolution_summary` TEXT NULL COMMENT '维修处理结果',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_hawk_device_aftersale_ticket_no` (`ticket_no`),
    KEY `idx_hawk_afs_club` (`club_id`, `status`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='鹰眼设备报修售后工单';
