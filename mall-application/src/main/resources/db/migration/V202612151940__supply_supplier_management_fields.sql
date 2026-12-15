-- =============================================================================
-- 增量迁移：补齐 04 供应商管理原型字段、子表扩展与按钮权限目录
-- =============================================================================

ALTER TABLE `supply_supplier`
    ADD COLUMN `short_name` VARCHAR(64) NULL COMMENT '供应商简称' AFTER `name`,
    ADD COLUMN `supplier_type` VARCHAR(32) NULL COMMENT '供应商类型(MANUFACTURER/BRAND_AGENT/DEALER/OEM)' AFTER `short_name`,
    ADD COLUMN `supplier_level` VARCHAR(32) NULL COMMENT '供应商等级(STRATEGIC/CORE/STANDARD/BACKUP)' AFTER `supplier_type`,
    ADD COLUMN `industry` VARCHAR(64) NULL COMMENT '所属行业' AFTER `supplier_level`,
    ADD COLUMN `main_category_name` VARCHAR(80) NULL COMMENT '主营供货品类' AFTER `industry`,
    ADD COLUMN `source_channel` VARCHAR(32) NULL COMMENT '供应商来源渠道' AFTER `main_category_name`,
    ADD COLUMN `registered_address` VARCHAR(255) NULL COMMENT '企业注册地址' AFTER `credit_code`,
    ADD COLUMN `legal_person` VARCHAR(80) NULL COMMENT '法人姓名' AFTER `detail_address`,
    ADD COLUMN `legal_phone` VARCHAR(24) NULL COMMENT '法人联系电话' AFTER `legal_person`,
    ADD COLUMN `settlement_mode` VARCHAR(32) NULL COMMENT '结算方式' AFTER `legal_phone`,
    ADD COLUMN `settlement_days` INT NOT NULL DEFAULT 0 COMMENT '账期天数' AFTER `settlement_mode`,
    ADD COLUMN `invoice_type` VARCHAR(32) NULL COMMENT '开票类型' AFTER `settlement_days`,
    ADD COLUMN `tax_rate` VARCHAR(16) NULL COMMENT '默认税率' AFTER `invoice_type`,
    ADD COLUMN `delivery_mode` VARCHAR(32) NULL COMMENT '交付方式' AFTER `tax_rate`,
    ADD COLUMN `lead_time_days` INT NULL COMMENT '预估交期(天)' AFTER `delivery_mode`,
    ADD COLUMN `nda_signed` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否签署保密协议' AFTER `lead_time_days`,
    ADD COLUMN `qa_signed` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否签署质量协议' AFTER `nda_signed`,
    ADD KEY `idx_supplier_type_level` (`deleted`, `supplier_type`, `supplier_level`, `id`);

ALTER TABLE `supply_supplier_contact`
    ADD COLUMN `contact_type` VARCHAR(32) NULL COMMENT '联系人类型(SALES/AFTERSALE/FINANCE/TECH)' AFTER `contact_name`;

ALTER TABLE `supply_supplier_bank_account`
    ADD COLUMN `cnaps_code` VARCHAR(32) NULL COMMENT '开户行联行号' AFTER `branch_name`;

ALTER TABLE `supply_supplier_certificate`
    ADD COLUMN `cert_name` VARCHAR(80) NULL COMMENT '证照名称' AFTER `cert_type`,
    MODIFY COLUMN `file_key` VARCHAR(512) NULL COMMENT '受控证照文件Key(允许后补传)';

-- 补充 04 供应商管理细粒度按钮权限
INSERT INTO `iam_permission` (`id`, `code`, `name`, `parent_id`, `view_key`, `scope_kind`, `sort_order`) VALUES
    (2211, 'suppliers.create', '新增供应商', 1006, NULL, 'GLOBAL', 10),
    (2212, 'suppliers.edit', '编辑供应商', 1006, NULL, 'GLOBAL', 20),
    (2213, 'suppliers.status', '启停 / 调整合作状态', 1006, NULL, 'GLOBAL', 30),
    (2214, 'suppliers.delete', '删除供应商', 1006, NULL, 'GLOBAL', 40);

-- 为运营管理员默认授予供应商管理页面及操作权限
INSERT IGNORE INTO `iam_role_grant` (`role_id`, `permission_id`, `data_scope`) VALUES
    (2, 1006, 'ALL'),
    (2, 2211, 'ALL'),
    (2, 2212, 'ALL'),
    (2, 2213, 'ALL'),
    (2, 2214, 'ALL');
