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
