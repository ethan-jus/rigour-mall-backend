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
