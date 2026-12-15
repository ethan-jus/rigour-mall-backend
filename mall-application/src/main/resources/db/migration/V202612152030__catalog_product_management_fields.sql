-- =============================================================================
-- 增量迁移：补齐 06 商品主档（SPU/SKU/属性）原型字段与按钮权限目录
-- =============================================================================

ALTER TABLE `catalog_spu`
    ADD COLUMN `short_name` VARCHAR(80) NULL COMMENT '商品简称' AFTER `name`,
    ADD COLUMN `description` TEXT NULL COMMENT '商品描述与卖点说明' AFTER `brand_name`,
    ADD COLUMN `image_key` VARCHAR(512) NULL COMMENT '商品主图对象存储Key' AFTER `description`,
    ADD COLUMN `aux_unit_name` VARCHAR(32) NULL COMMENT '辅助计量单位(如箱/包)' AFTER `unit_name`,
    ADD COLUMN `box_ratio` INT NOT NULL DEFAULT 1 COMMENT '默认箱规换算比例(1辅助单位=N主单位)' AFTER `aux_unit_name`,
    ADD COLUMN `tax_rate` VARCHAR(16) NULL COMMENT '商品税率(如13%)' AFTER `box_ratio`,
    ADD COLUMN `need_cert` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否需要资质校验' AFTER `tax_rate`,
    ADD COLUMN `lead_time_days` INT NULL COMMENT '参考交货周期(天)' AFTER `need_cert`,
    ADD COLUMN `tags` VARCHAR(255) NULL COMMENT '商品标签(逗号分隔)' AFTER `lead_time_days`,
    ADD COLUMN `remark` VARCHAR(500) NULL COMMENT '备注' AFTER `tags`;

ALTER TABLE `catalog_product_attribute`
    ADD COLUMN `show_front` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否前台展示' AFTER `attr_value`;

ALTER TABLE `catalog_sku`
    ADD COLUMN `cost_price` DECIMAL(18,2) NULL COMMENT '参考成本价(元,可选)' AFTER `base_price`;

-- 补充 06 商品列表细粒度按钮权限
INSERT INTO `iam_permission` (`id`, `code`, `name`, `parent_id`, `view_key`, `scope_kind`, `sort_order`) VALUES
    (2221, 'products.create', '新增商品主档', 1008, NULL, 'GLOBAL', 10),
    (2222, 'products.edit', '编辑商品主档', 1008, NULL, 'GLOBAL', 20),
    (2223, 'products.status', '启停 / 调整商品状态', 1008, NULL, 'GLOBAL', 30),
    (2224, 'products.delete', '删除商品主档', 1008, NULL, 'GLOBAL', 40);

-- 为运营管理员默认授予商品列表操作权限
INSERT IGNORE INTO `iam_role_grant` (`role_id`, `permission_id`, `data_scope`) VALUES
    (2, 1008, 'ALL'),
    (2, 2221, 'ALL'),
    (2, 2222, 'ALL'),
    (2, 2223, 'ALL'),
    (2, 2224, 'ALL');
