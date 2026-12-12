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
