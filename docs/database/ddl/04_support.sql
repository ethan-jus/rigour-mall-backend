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
