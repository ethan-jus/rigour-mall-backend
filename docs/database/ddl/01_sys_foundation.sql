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
