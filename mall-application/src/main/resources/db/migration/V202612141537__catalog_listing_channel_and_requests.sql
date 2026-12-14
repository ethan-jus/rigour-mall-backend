-- 补齐在售货架的渠道、业务编号与发布生命周期，业务关系由稳定的商品和 SKU 编码承接。
ALTER TABLE `catalog_listing`
    ADD COLUMN `sale_product_no` VARCHAR(40) NULL COMMENT '在售商品编号' AFTER `id`,
    ADD COLUMN `product_code` VARCHAR(64) NULL COMMENT '商品编码，逻辑关联 catalog_spu.code' AFTER `spu_id`,
    ADD COLUMN `sku_code` VARCHAR(64) NULL COMMENT 'SKU 编码，逻辑关联 catalog_sku.sku_code' AFTER `product_code`,
    ADD COLUMN `channel_code` VARCHAR(24) NOT NULL DEFAULT 'MINI_PROGRAM' COMMENT '销售渠道编码' AFTER `sku_code`,
    ADD COLUMN `sale_unit_mode` VARCHAR(12) NOT NULL DEFAULT 'SINGLE' COMMENT '本货架售卖单位(SINGLE单个/CASE整箱)' AFTER `sale_price`,
    ADD COLUMN `box_qty` INT NOT NULL DEFAULT 1 COMMENT '每箱基础件数' AFTER `sale_unit_mode`,
    ADD COLUMN `description` TEXT NULL COMMENT '在售商品描述' AFTER `status`,
    ADD COLUMN `first_published_at` DATETIME(6) NULL COMMENT '首次发布时间(UTC)' AFTER `sort_order`,
    ADD COLUMN `off_shelf_at` DATETIME(6) NULL COMMENT '最近停售时间(UTC)' AFTER `published_at`,
    CHANGE COLUMN `version` `revision` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    CHANGE COLUMN `created_at` `created_time` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    CHANGE COLUMN `updated_at` `updated_time` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '未发布草稿受控删除标记',
    ADD COLUMN `active_flag` TINYINT GENERATED ALWAYS AS (CASE WHEN `deleted` = 0 THEN 1 END) STORED
        COMMENT '有效货架唯一键标记，已删除草稿不占用渠道与SKU组合' AFTER `deleted`;

-- 旧货架只覆盖小程序。只回填已知的发布时间，停售时间留空待真实操作写入。
UPDATE `catalog_listing` AS listing
LEFT JOIN `catalog_sku` AS sku ON sku.`id` = listing.`sku_id`
LEFT JOIN `catalog_spu` AS spu ON spu.`id` = sku.`spu_id` AND spu.`id` = listing.`spu_id`
SET listing.`sale_product_no` = CONCAT('SAL-', listing.`id`),
    listing.`product_code` = spu.`code`,
    listing.`sku_code` = sku.`sku_code`,
    listing.`sale_unit_mode` = CASE WHEN sku.`sale_uom` = 'BOX' THEN 'CASE' ELSE 'SINGLE' END,
    listing.`box_qty` = CASE WHEN sku.`pieces_per_box` > 0 THEN sku.`pieces_per_box` ELSE 1 END,
    listing.`description` = '',
    listing.`first_published_at` = listing.`published_at`,
    listing.`status` = CASE listing.`status`
        WHEN 'DRAFT' THEN 'PENDING'
        WHEN 'PUBLISHED' THEN 'ON_SALE'
        WHEN 'UNPUBLISHED' THEN 'PENDING'
        WHEN 'DISCONTINUED' THEN 'OFF_SHELF'
        ELSE listing.`status`
    END,
    listing.`updated_time` = listing.`updated_time`;

ALTER TABLE `catalog_listing`
    MODIFY COLUMN `sale_product_no` VARCHAR(40) NOT NULL COMMENT '在售商品编号',
    MODIFY COLUMN `sku_id` BIGINT UNSIGNED NOT NULL COMMENT '从 SKU 编码解析的原有 SKU ID',
    MODIFY COLUMN `spu_id` BIGINT UNSIGNED NOT NULL COMMENT '从商品编码解析的原有 SPU ID',
    MODIFY COLUMN `product_code` VARCHAR(64) NOT NULL COMMENT '商品编码，逻辑关联 catalog_spu.code',
    MODIFY COLUMN `sku_code` VARCHAR(64) NOT NULL COMMENT 'SKU 编码，逻辑关联 catalog_sku.sku_code',
    MODIFY COLUMN `status` VARCHAR(32) NOT NULL DEFAULT 'PENDING' COMMENT '货架状态(PENDING/ON_SALE/OFF_SHELF)',
    MODIFY COLUMN `description` TEXT NOT NULL COMMENT '在售商品描述',
    DROP INDEX `uk_catalog_listing_sku_id`,
    DROP INDEX `idx_listing_status`,
    ADD UNIQUE KEY `uk_listing_sale_product_no` (`sale_product_no`),
    ADD UNIQUE KEY `uk_listing_channel_sku` (`channel_code`, `sku_code`, `active_flag`),
    ADD KEY `idx_listing_channel_status` (`channel_code`, `deleted`, `status`, `sort_order`, `id`),
    ADD KEY `idx_listing_channel_recent` (`channel_code`, `deleted`, `updated_time`, `id`),
    ADD KEY `idx_listing_product_code` (`product_code`, `sku_code`),
    ADD CHECK (`status` IN ('PENDING', 'ON_SALE', 'OFF_SHELF')),
    ADD CHECK (`sale_unit_mode` IN ('SINGLE', 'CASE') AND `box_qty` > 0),
    ADD CHECK (`deleted` IN (0, 1));

-- 图片以货架业务编号归属，旧 listing_id 保留用于历史数据追溯。
ALTER TABLE `catalog_listing_image`
    ADD COLUMN `sale_product_no` VARCHAR(40) NULL COMMENT '关联货架业务编号' AFTER `listing_id`,
    ADD COLUMN `revision` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号' AFTER `is_cover`,
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID' AFTER `revision`,
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL COMMENT '更新人员工ID' AFTER `created_by`,
    CHANGE COLUMN `created_at` `created_time` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    CHANGE COLUMN `updated_at` `updated_time` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '图片删除标记';

UPDATE `catalog_listing_image` AS image
JOIN `catalog_listing` AS listing ON listing.`id` = image.`listing_id`
SET image.`sale_product_no` = listing.`sale_product_no`,
    image.`updated_time` = image.`updated_time`;

ALTER TABLE `catalog_listing_image`
    MODIFY COLUMN `sale_product_no` VARCHAR(40) NOT NULL COMMENT '关联货架业务编号',
    ADD KEY `idx_listing_img_listing_no` (`sale_product_no`, `deleted`, `sort_order`, `id`),
    ADD CHECK (`deleted` IN (0, 1));

-- 在售新增、编辑与状态变更分别按员工、动作和请求键去重。
-- 货架更新及成功结果在同一事务提交，重试返回当次结果，避免重复发布与重复写审计。
CREATE TABLE `catalog_listing_request` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `actor_id` BIGINT UNSIGNED NOT NULL COMMENT '操作人员工ID(逻辑引用iam_account.id)',
    `action` VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '写入动作(CREATE/UPDATE/STATUS)',
    `request_key` VARCHAR(128) COLLATE utf8mb4_0900_bin NOT NULL COMMENT '客户端请求幂等键',
    `request_hash` CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '归一化业务请求SHA-256摘要',
    `result_json` JSON NULL COMMENT '操作成功时保存的不可变响应',
    `revision` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NOT NULL COMMENT '创建人员工ID',
    `created_time` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '更新人员工ID',
    `updated_time` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '删除标记，正常幂等记录始终保留',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_listing_request_actor_action_key` (`actor_id`, `action`, `request_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='在售货架写入请求及幂等结果';
