-- =============================================================================
-- 增量迁移：补齐 05 品类管理原型字段与按钮权限目录
-- =============================================================================

ALTER TABLE `catalog_category`
    ADD COLUMN `short_name` VARCHAR(40) NULL COMMENT '品类简称' AFTER `name`,
    ADD COLUMN `alias` VARCHAR(120) NULL COMMENT '品类别名/搜索同义词' AFTER `short_name`,
    ADD COLUMN `icon_key` VARCHAR(512) NULL COMMENT '品类图标标识或对象存储Key' AFTER `alias`,
    ADD COLUMN `description` VARCHAR(500) NULL COMMENT '品类描述与适用范围' AFTER `icon_key`,
    ADD COLUMN `status` VARCHAR(32) NOT NULL DEFAULT 'DRAFT' COMMENT '品类状态(DRAFT草稿/ENABLED启用/DISABLED停用/ARCHIVED归档)' AFTER `default_credit_term_code`,
    ADD COLUMN `published` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否已发布可用(1已发布/0待发布)' AFTER `status`,
    ADD COLUMN `default_supplier_id` BIGINT UNSIGNED NULL COMMENT '默认供应商ID(逻辑引用supply_supplier.id)' AFTER `published`,
    ADD KEY `idx_category_status_pub` (`deleted`, `status`, `published`, `sort_order`, `id`);

-- 将存量已启用品类同步为 ENABLED + 已发布状态，保持与既有测试/业务数据兼容
UPDATE `catalog_category`
SET `status` = CASE WHEN `enabled` = 1 THEN 'ENABLED' ELSE 'DISABLED' END,
    `published` = CASE WHEN `enabled` = 1 THEN 1 ELSE 0 END
WHERE `deleted` = 0;

-- 补充 05 品类管理细粒度按钮权限
INSERT INTO `iam_permission` (`id`, `code`, `name`, `parent_id`, `view_key`, `scope_kind`, `sort_order`) VALUES
    (2201, 'categories.create', '新增品类', 1007, NULL, 'GLOBAL', 10),
    (2202, 'categories.edit', '编辑品类', 1007, NULL, 'GLOBAL', 20),
    (2203, 'categories.publish', '发布 / 取消发布品类', 1007, NULL, 'GLOBAL', 30),
    (2204, 'categories.delete', '删除品类', 1007, NULL, 'GLOBAL', 40);

-- 为运营管理员默认授予品类管理页面及操作权限
INSERT IGNORE INTO `iam_role_grant` (`role_id`, `permission_id`, `data_scope`) VALUES
    (2, 1007, 'ALL'),
    (2, 2201, 'ALL'),
    (2, 2202, 'ALL'),
    (2, 2203, 'ALL'),
    (2, 2204, 'ALL');
