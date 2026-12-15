-- 商城业务表统一使用 version、created_by、created_at、updated_by、updated_at、deleted。
-- 旧货架及促销的同义审计列直接改名，保留原数据、索引和默认值。
-- supply_stock_plan / supply_stock_plan_review 的 revision 是备货审批轮次，保留独立业务语义。
-- 既有行只从已知来源补审计时间；历史未知值继续保留 NULL。只追加记录仅在插入时默认记时。
-- 公共 deleted 不改变原有停用、撤权、物理清理及历史保留策略。

ALTER TABLE `aftersale_event`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `created_at` DATETIME(6) NULL DEFAULT NULL COMMENT '创建时间（UTC），未知历史值为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_at` DATETIME(6) NULL DEFAULT NULL COMMENT '更新时间（UTC），未知历史值为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

UPDATE `aftersale_event`
SET `created_at` = `occurred_at`,
    `updated_at` = `occurred_at`
WHERE `created_at` IS NULL OR `updated_at` IS NULL;

ALTER TABLE `aftersale_event`
    MODIFY COLUMN `created_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间（UTC），未知历史值为空',
    MODIFY COLUMN `updated_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC），未知历史值为空';

ALTER TABLE `aftersale_event_item`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `aftersale_evidence`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_at` DATETIME(6) NULL DEFAULT NULL COMMENT '更新时间（UTC），未知历史值为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

UPDATE `aftersale_evidence`
SET `updated_at` = `created_at`
WHERE `updated_at` IS NULL;

ALTER TABLE `aftersale_evidence`
    MODIFY COLUMN `updated_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC），未知历史值为空';

ALTER TABLE `aftersale_request`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `aftersale_request_item`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除',
    MODIFY COLUMN `sku_id` BIGINT UNSIGNED NOT NULL COMMENT '申请售后的SKU内部ID';

ALTER TABLE `catalog_business_sequence`
    RENAME COLUMN `revision` TO `version`,
    RENAME COLUMN `created_time` TO `created_at`,
    RENAME COLUMN `updated_time` TO `updated_at`;

ALTER TABLE `catalog_cash_discount_rule`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `catalog_listing`
    RENAME COLUMN `revision` TO `version`,
    RENAME COLUMN `created_time` TO `created_at`,
    RENAME COLUMN `updated_time` TO `updated_at`;

ALTER TABLE `catalog_listing_image`
    RENAME COLUMN `revision` TO `version`,
    RENAME COLUMN `created_time` TO `created_at`,
    RENAME COLUMN `updated_time` TO `updated_at`;

ALTER TABLE `catalog_listing_request`
    RENAME COLUMN `revision` TO `version`,
    RENAME COLUMN `created_time` TO `created_at`,
    RENAME COLUMN `updated_time` TO `updated_at`;

ALTER TABLE `catalog_product_attribute`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `catalog_promo_gift_request`
    RENAME COLUMN `revision` TO `version`,
    RENAME COLUMN `created_time` TO `created_at`,
    RENAME COLUMN `updated_time` TO `updated_at`;

ALTER TABLE `catalog_promo_gift_rule`
    RENAME COLUMN `revision` TO `version`,
    RENAME COLUMN `created_time` TO `created_at`,
    RENAME COLUMN `updated_time` TO `updated_at`;

ALTER TABLE `catalog_promo_gift_rule_item`
    RENAME COLUMN `revision` TO `version`,
    RENAME COLUMN `created_time` TO `created_at`,
    RENAME COLUMN `updated_time` TO `updated_at`;

ALTER TABLE `catalog_sku`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `contract_order_agreement`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `contract_template_version`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `credit_account`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `credit_movement`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_at` DATETIME(6) NULL DEFAULT NULL COMMENT '更新时间（UTC），未知历史值为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

UPDATE `credit_movement`
SET `updated_at` = `created_at`
WHERE `updated_at` IS NULL;

ALTER TABLE `credit_movement`
    MODIFY COLUMN `updated_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC），未知历史值为空';

ALTER TABLE `credit_payment_term_option`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `credit_repayment_reminder`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `credit_reservation`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `credit_risk_policy`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `customer_club`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `customer_club_level_change`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_at` DATETIME(6) NULL DEFAULT NULL COMMENT '更新时间（UTC），未知历史值为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

UPDATE `customer_club_level_change`
SET `updated_at` = `created_at`
WHERE `updated_at` IS NULL;

ALTER TABLE `customer_club_level_change`
    MODIFY COLUMN `updated_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC），未知历史值为空';

ALTER TABLE `customer_club_level_rule`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `customer_club_order_access_grant`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `customer_club_purchase_role`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `customer_user_address`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `finance_after_sale_adjustment`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `finance_invoice_document`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `finance_invoice_document_order`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `finance_invoice_file_version`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_at` DATETIME(6) NULL DEFAULT NULL COMMENT '更新时间（UTC），未知历史值为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `finance_invoice_file_version`
    MODIFY COLUMN `updated_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC），未知历史值为空';

ALTER TABLE `finance_invoice_order`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `finance_invoice_request`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `finance_invoice_request_event`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `created_at` DATETIME(6) NULL DEFAULT NULL COMMENT '创建时间（UTC），未知历史值为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_at` DATETIME(6) NULL DEFAULT NULL COMMENT '更新时间（UTC），未知历史值为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

UPDATE `finance_invoice_request_event`
SET `created_at` = `occurred_at`,
    `updated_at` = `occurred_at`
WHERE `created_at` IS NULL OR `updated_at` IS NULL;

ALTER TABLE `finance_invoice_request_event`
    MODIFY COLUMN `created_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间（UTC），未知历史值为空',
    MODIFY COLUMN `updated_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC），未知历史值为空';

ALTER TABLE `finance_payment_txn`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `finance_receipt`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `finance_receipt_allocation`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_at` DATETIME(6) NULL DEFAULT NULL COMMENT '更新时间（UTC），未知历史值为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

UPDATE `finance_receipt_allocation`
SET `updated_at` = `created_at`
WHERE `updated_at` IS NULL;

ALTER TABLE `finance_receipt_allocation`
    MODIFY COLUMN `updated_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC），未知历史值为空';

ALTER TABLE `finance_receipt_attachment`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_at` DATETIME(6) NULL DEFAULT NULL COMMENT '更新时间（UTC），未知历史值为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

UPDATE `finance_receipt_attachment`
SET `updated_at` = `created_at`
WHERE `updated_at` IS NULL;

ALTER TABLE `finance_receipt_attachment`
    MODIFY COLUMN `updated_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC），未知历史值为空';

ALTER TABLE `finance_receivable`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `finance_receivable_part`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `finance_refund_txn`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `finance_supplier_invoice`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_at` DATETIME(6) NULL DEFAULT NULL COMMENT '更新时间（UTC），未知历史值为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `finance_supplier_invoice`
    MODIFY COLUMN `updated_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC），未知历史值为空';

ALTER TABLE `finance_supplier_payable`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `finance_supplier_payment`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_at` DATETIME(6) NULL DEFAULT NULL COMMENT '更新时间（UTC），未知历史值为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

UPDATE `finance_supplier_payment`
SET `updated_at` = `created_at`
WHERE `updated_at` IS NULL;

ALTER TABLE `finance_supplier_payment`
    MODIFY COLUMN `updated_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC），未知历史值为空';

ALTER TABLE `finance_supplier_payment_voucher`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_at` DATETIME(6) NULL DEFAULT NULL COMMENT '更新时间（UTC），未知历史值为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

UPDATE `finance_supplier_payment_voucher`
SET `updated_at` = `created_at`
WHERE `updated_at` IS NULL;

ALTER TABLE `finance_supplier_payment_voucher`
    MODIFY COLUMN `updated_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC），未知历史值为空';

ALTER TABLE `hawk_club_mapping`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `hawk_device_aftersale`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `hawk_device_binding`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `hawk_renewal_order`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `iam_account_role`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_at` DATETIME(6) NULL DEFAULT NULL COMMENT '更新时间（UTC），未知历史值为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

UPDATE `iam_account_role`
SET `updated_at` = `created_at`
WHERE `updated_at` IS NULL;

ALTER TABLE `iam_account_role`
    MODIFY COLUMN `updated_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC），未知历史值为空';

ALTER TABLE `iam_account_unit`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_at` DATETIME(6) NULL DEFAULT NULL COMMENT '更新时间（UTC），未知历史值为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

UPDATE `iam_account_unit`
SET `updated_at` = `created_at`
WHERE `updated_at` IS NULL;

ALTER TABLE `iam_account_unit`
    MODIFY COLUMN `updated_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC），未知历史值为空';

ALTER TABLE `iam_audit`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `created_at` DATETIME(6) NULL DEFAULT NULL COMMENT '创建时间（UTC），未知历史值为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_at` DATETIME(6) NULL DEFAULT NULL COMMENT '更新时间（UTC），未知历史值为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

UPDATE `iam_audit`
SET `created_at` = `occurred_at`,
    `updated_at` = `occurred_at`
WHERE `created_at` IS NULL OR `updated_at` IS NULL;

ALTER TABLE `iam_audit`
    MODIFY COLUMN `created_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间（UTC），未知历史值为空',
    MODIFY COLUMN `updated_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC），未知历史值为空';

ALTER TABLE `iam_audit_unit`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `created_at` DATETIME(6) NULL DEFAULT NULL COMMENT '创建时间（UTC），未知历史值为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_at` DATETIME(6) NULL DEFAULT NULL COMMENT '更新时间（UTC），未知历史值为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `iam_audit_unit`
    MODIFY COLUMN `created_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间（UTC），未知历史值为空',
    MODIFY COLUMN `updated_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC），未知历史值为空';

ALTER TABLE `iam_permission`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `iam_role_grant`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_at` DATETIME(6) NULL DEFAULT NULL COMMENT '更新时间（UTC），未知历史值为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

UPDATE `iam_role_grant`
SET `updated_at` = `created_at`
WHERE `updated_at` IS NULL;

ALTER TABLE `iam_role_grant`
    MODIFY COLUMN `updated_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC），未知历史值为空';

ALTER TABLE `iam_unit`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `identity_user`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `identity_wechat_binding`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `operations_daily_sales_summary`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `created_at` DATETIME(6) NULL DEFAULT NULL COMMENT '创建时间（UTC），未知历史值为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_at` DATETIME(6) NULL DEFAULT NULL COMMENT '更新时间（UTC），未知历史值为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

UPDATE `operations_daily_sales_summary`
SET `updated_at` = `refreshed_at`
WHERE `updated_at` IS NULL;

ALTER TABLE `operations_daily_sales_summary`
    MODIFY COLUMN `created_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间（UTC），未知历史值为空',
    MODIFY COLUMN `updated_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC），未知历史值为空';

ALTER TABLE `operations_home_setting`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `operations_pending_task`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `operations_region_sales_summary`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `created_at` DATETIME(6) NULL DEFAULT NULL COMMENT '创建时间（UTC），未知历史值为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_at` DATETIME(6) NULL DEFAULT NULL COMMENT '更新时间（UTC），未知历史值为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

UPDATE `operations_region_sales_summary`
SET `updated_at` = `refreshed_at`
WHERE `updated_at` IS NULL;

ALTER TABLE `operations_region_sales_summary`
    MODIFY COLUMN `created_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间（UTC），未知历史值为空',
    MODIFY COLUMN `updated_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC），未知历史值为空';

ALTER TABLE `operations_user_browse_event`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `created_at` DATETIME(6) NULL DEFAULT NULL COMMENT '创建时间（UTC），未知历史值为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_at` DATETIME(6) NULL DEFAULT NULL COMMENT '更新时间（UTC），未知历史值为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

UPDATE `operations_user_browse_event`
SET `created_at` = `browsed_at`,
    `updated_at` = `browsed_at`
WHERE `created_at` IS NULL OR `updated_at` IS NULL;

ALTER TABLE `operations_user_browse_event`
    MODIFY COLUMN `created_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间（UTC），未知历史值为空',
    MODIFY COLUMN `updated_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC），未知历史值为空';

ALTER TABLE `supply_delivery_exception`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `supply_evidence`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_at` DATETIME(6) NULL DEFAULT NULL COMMENT '更新时间（UTC），未知历史值为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `supply_evidence`
    MODIFY COLUMN `updated_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC），未知历史值为空';

ALTER TABLE `supply_fulfillment_policy`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `supply_fulfillment_task`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `supply_inventory_ledger`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_at` DATETIME(6) NULL DEFAULT NULL COMMENT '更新时间（UTC），未知历史值为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

UPDATE `supply_inventory_ledger`
SET `updated_at` = `created_at`
WHERE `updated_at` IS NULL;

ALTER TABLE `supply_inventory_ledger`
    MODIFY COLUMN `updated_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC），未知历史值为空';

ALTER TABLE `supply_inventory_lot`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `supply_inventory_operation`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_at` DATETIME(6) NULL DEFAULT NULL COMMENT '更新时间（UTC），未知历史值为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

UPDATE `supply_inventory_operation`
SET `updated_at` = `created_at`
WHERE `updated_at` IS NULL;

ALTER TABLE `supply_inventory_operation`
    MODIFY COLUMN `updated_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC），未知历史值为空';

ALTER TABLE `supply_order_gift_movement`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_at` DATETIME(6) NULL DEFAULT NULL COMMENT '更新时间（UTC），未知历史值为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

UPDATE `supply_order_gift_movement`
SET `updated_at` = `created_at`
WHERE `updated_at` IS NULL;

ALTER TABLE `supply_order_gift_movement`
    MODIFY COLUMN `updated_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC），未知历史值为空';

ALTER TABLE `supply_purchase_delivery`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `supply_purchase_delivery_item`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `supply_purchase_receipt`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `supply_purchase_receipt_item`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `supply_shipment`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `supply_shipment_item`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `supply_shipment_tracking`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `supply_stock_plan_item`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `supply_stock_plan_review`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `created_at` DATETIME(6) NULL DEFAULT NULL COMMENT '创建时间（UTC），未知历史值为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_at` DATETIME(6) NULL DEFAULT NULL COMMENT '更新时间（UTC），未知历史值为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

UPDATE `supply_stock_plan_review`
SET `created_at` = `reviewed_at`,
    `updated_at` = `reviewed_at`
WHERE `created_at` IS NULL OR `updated_at` IS NULL;

ALTER TABLE `supply_stock_plan_review`
    MODIFY COLUMN `created_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间（UTC），未知历史值为空',
    MODIFY COLUMN `updated_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC），未知历史值为空';

ALTER TABLE `supply_transfer_order`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `supply_transfer_order_item`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `supply_transfer_receipt`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `supply_transfer_receipt_item`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `supply_warehouse_coverage`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `supply_warehouse_inventory`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `support_setting`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `support_ticket`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `support_ticket_attachment`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_at` DATETIME(6) NULL DEFAULT NULL COMMENT '更新时间（UTC），未知历史值为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

UPDATE `support_ticket_attachment`
SET `updated_at` = `created_at`
WHERE `updated_at` IS NULL;

ALTER TABLE `support_ticket_attachment`
    MODIFY COLUMN `updated_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC），未知历史值为空';

ALTER TABLE `support_ticket_message`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_at` DATETIME(6) NULL DEFAULT NULL COMMENT '更新时间（UTC），未知历史值为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

UPDATE `support_ticket_message`
SET `updated_at` = `created_at`
WHERE `updated_at` IS NULL;

ALTER TABLE `support_ticket_message`
    MODIFY COLUMN `updated_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC），未知历史值为空';

ALTER TABLE `sys_callback_inbox`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `created_at` DATETIME(6) NULL DEFAULT NULL COMMENT '创建时间（UTC），未知历史值为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_at` DATETIME(6) NULL DEFAULT NULL COMMENT '更新时间（UTC），未知历史值为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

UPDATE `sys_callback_inbox`
SET `created_at` = `received_at`,
    `updated_at` = COALESCE(`processed_at`, `received_at`)
WHERE `created_at` IS NULL OR `updated_at` IS NULL;

ALTER TABLE `sys_callback_inbox`
    MODIFY COLUMN `created_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间（UTC），未知历史值为空',
    MODIFY COLUMN `updated_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC），未知历史值为空';

ALTER TABLE `sys_config`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `sys_file_object`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_at` DATETIME(6) NULL DEFAULT NULL COMMENT '更新时间（UTC），未知历史值为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

UPDATE `sys_file_object`
SET `updated_at` = `created_at`
WHERE `updated_at` IS NULL;

ALTER TABLE `sys_file_object`
    MODIFY COLUMN `updated_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC），未知历史值为空';

ALTER TABLE `sys_import_job`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `sys_outbox_event`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `sys_region`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `trade_cart_item`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `trade_club_order_verification`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `trade_delivery_acceptance`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_at` DATETIME(6) NULL DEFAULT NULL COMMENT '更新时间（UTC），未知历史值为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

UPDATE `trade_delivery_acceptance`
SET `updated_at` = `created_at`
WHERE `updated_at` IS NULL;

ALTER TABLE `trade_delivery_acceptance`
    MODIFY COLUMN `updated_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC），未知历史值为空';

ALTER TABLE `trade_delivery_acceptance_item`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `trade_order`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `trade_order_address_snapshot`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_at` DATETIME(6) NULL DEFAULT NULL COMMENT '更新时间（UTC），未知历史值为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

UPDATE `trade_order_address_snapshot`
SET `updated_at` = `created_at`
WHERE `updated_at` IS NULL;

ALTER TABLE `trade_order_address_snapshot`
    MODIFY COLUMN `updated_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC），未知历史值为空';

ALTER TABLE `trade_order_gift`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `trade_order_item`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除',
    MODIFY COLUMN `spu_id` BIGINT UNSIGNED NOT NULL COMMENT '成交商品SPU内部ID',
    MODIFY COLUMN `sku_id` BIGINT UNSIGNED NOT NULL COMMENT '成交商品SKU内部ID';

ALTER TABLE `trade_order_price_version`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_at` DATETIME(6) NULL DEFAULT NULL COMMENT '更新时间（UTC），未知历史值为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

ALTER TABLE `trade_order_price_version`
    MODIFY COLUMN `updated_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC），未知历史值为空';

ALTER TABLE `trade_order_status_log`
    ADD COLUMN `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    ADD COLUMN `created_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '创建人员工ID，未知或无员工时为空',
    ADD COLUMN `created_at` DATETIME(6) NULL DEFAULT NULL COMMENT '创建时间（UTC），未知历史值为空',
    ADD COLUMN `updated_by` BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '更新人员工ID，未知或无员工时为空',
    ADD COLUMN `updated_at` DATETIME(6) NULL DEFAULT NULL COMMENT '更新时间（UTC），未知历史值为空',
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';

UPDATE `trade_order_status_log`
SET `created_at` = `occurred_at`,
    `updated_at` = `occurred_at`
WHERE `created_at` IS NULL OR `updated_at` IS NULL;

ALTER TABLE `trade_order_status_log`
    MODIFY COLUMN `created_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间（UTC），未知历史值为空',
    MODIFY COLUMN `updated_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC），未知历史值为空';

ALTER TABLE `trade_policy_version`
    ADD COLUMN `deleted` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除';
