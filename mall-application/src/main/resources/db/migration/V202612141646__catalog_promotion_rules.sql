-- 复用赠品活动的主键和原规则编号，保留旧规格字段供历史追溯。
ALTER TABLE catalog_promo_gift_rule
    CHANGE COLUMN rule_code rule_no VARCHAR(64) NOT NULL COMMENT '稳定的促销规则编号',
    CHANGE COLUMN name rule_name VARCHAR(120) NOT NULL COMMENT '促销规则名称',
    CHANGE COLUMN version revision BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    CHANGE COLUMN created_at created_time DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    CHANGE COLUMN updated_at updated_time DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    MODIFY COLUMN trigger_sku_id BIGINT UNSIGNED NULL COMMENT '旧触发SKU，仅保留历史值',
    MODIFY COLUMN trigger_min_qty INT NULL COMMENT '旧触发最低件数，仅保留历史值',
    MODIFY COLUMN gift_sku_id BIGINT UNSIGNED NULL COMMENT '旧赠品SKU，仅保留历史值',
    MODIFY COLUMN gift_qty INT NULL COMMENT '旧赠送件数，仅保留历史值',
    MODIFY COLUMN valid_from DATETIME(6) NULL COMMENT '原定时规则的生效时间(UTC)',
    ADD COLUMN channel_code VARCHAR(24) NOT NULL DEFAULT 'MINI_PROGRAM' COMMENT '销售渠道编码' AFTER rule_no,
    ADD COLUMN rule_type VARCHAR(16) NOT NULL DEFAULT 'PRODUCT_GIFT' COMMENT '类型(PRODUCT_GIFT商品买赠/DEFAULT_GIFT默认满额赠)' AFTER channel_code,
    ADD COLUMN rule_status VARCHAR(16) NOT NULL DEFAULT 'DRAFT' COMMENT '状态(DRAFT未生效/ACTIVE已生效/DISABLED已停用)' AFTER rule_name,
    ADD COLUMN min_order_amount DECIMAL(21,4) NOT NULL DEFAULT 0 COMMENT '折前订单金额门槛（人民币元）' AFTER rule_status,
    ADD COLUMN activated_time DATETIME(6) NULL COMMENT '最近生效时间(UTC)' AFTER min_order_amount,
    ADD COLUMN deleted TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志(1已删除、0有效)' AFTER updated_time,
    ADD COLUMN default_slot TINYINT GENERATED ALWAYS AS (CASE WHEN rule_type = 'DEFAULT_GIFT' AND deleted = 0 THEN 1 END) STORED COMMENT '每渠道唯一的有效默认配置',
    RENAME INDEX uk_catalog_promo_gift_rule_rule_code TO uk_promotion_rule_no,
    ADD UNIQUE KEY uk_promotion_channel_default (channel_code, default_slot),
    ADD KEY idx_promotion_channel_status (channel_code, rule_type, deleted, rule_status, updated_time, id),
    ADD KEY idx_promotion_channel_updated (channel_code, rule_type, deleted, updated_time, id);

-- 迁移过往实际到期、曾成交的证据。旧记录的时间窗和 SKU ID 原样保留。
UPDATE catalog_promo_gift_rule AS promo
LEFT JOIN catalog_sku AS trigger_sku ON trigger_sku.id = promo.trigger_sku_id
LEFT JOIN catalog_sku AS gift_sku ON gift_sku.id = promo.gift_sku_id
LEFT JOIN (SELECT promo_rule_id, MIN(created_at) AS first_used_at FROM trade_order_gift GROUP BY promo_rule_id) AS used
    ON used.promo_rule_id = promo.id
SET promo.rule_status = CASE
        WHEN promo.enabled = 0 OR (promo.valid_to IS NOT NULL AND promo.valid_to <= UTC_TIMESTAMP(6)) THEN 'DISABLED'
        WHEN trigger_sku.id IS NULL OR gift_sku.id IS NULL OR promo.trigger_min_qty <= 0 OR promo.gift_qty <= 0 THEN 'DISABLED'
        WHEN promo.valid_from > UTC_TIMESTAMP(6) THEN 'DRAFT'
        ELSE 'ACTIVE' END,
    promo.activated_time = CASE
        WHEN used.first_used_at IS NOT NULL THEN LEAST(promo.valid_from, used.first_used_at)
        WHEN promo.valid_from <= UTC_TIMESTAMP(6) THEN promo.valid_from
        ELSE NULL END,
    promo.updated_time = promo.updated_time;

ALTER TABLE catalog_promo_gift_rule
    ADD CONSTRAINT chk_promotion_type CHECK (rule_type IN ('PRODUCT_GIFT', 'DEFAULT_GIFT')),
    ADD CONSTRAINT chk_promotion_status CHECK (rule_status IN ('DRAFT', 'ACTIVE', 'DISABLED')),
    ADD CONSTRAINT chk_promotion_min_amount CHECK (min_order_amount >= 0 AND (rule_type <> 'DEFAULT_GIFT' OR min_order_amount > 0)),
    ADD CONSTRAINT chk_promotion_activation CHECK (rule_status <> 'ACTIVE' OR activated_time IS NOT NULL),
    ADD CONSTRAINT chk_promotion_deleted CHECK (deleted IN (0, 1));

CREATE TABLE catalog_promo_gift_rule_item (
    id BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    rule_no VARCHAR(64) NOT NULL COMMENT '促销规则编号，逻辑关联 catalog_promo_gift_rule.rule_no',
    item_role VARCHAR(12) NOT NULL COMMENT '商品角色(CONDITION门槛商品/GIFT赠品)',
    sku_code VARCHAR(64) NOT NULL COMMENT 'SKU 编码，逻辑关联 catalog_sku.sku_code',
    quantity INT NOT NULL COMMENT '购买或赠送数量，按规则填写的单位计',
    unit_mode VARCHAR(12) NOT NULL COMMENT '单位模式(SINGLE单个/CASE整箱)',
    pack_qty INT NOT NULL COMMENT '保存配置时每个规则单位所含的基础件数',
    revision BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    created_by BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    created_time DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    updated_by BIGINT UNSIGNED NULL COMMENT '更新人员工ID',
    updated_time DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    deleted TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志(1已删除、0有效)',
    active_slot TINYINT GENERATED ALWAYS AS (CASE WHEN deleted = 0 THEN 1 END) STORED COMMENT '每个规则每类商品仅一条有效明细',
    PRIMARY KEY (id),
    UNIQUE KEY uk_promotion_item_role (rule_no, item_role, active_slot),
    KEY idx_promotion_item_sku (sku_code, item_role, rule_no),
    CONSTRAINT chk_promotion_item_role CHECK (item_role IN ('CONDITION', 'GIFT')),
    CONSTRAINT chk_promotion_item_unit CHECK (unit_mode IN ('SINGLE', 'CASE') AND (unit_mode <> 'SINGLE' OR pack_qty = 1)),
    CONSTRAINT chk_promotion_item_quantity CHECK (quantity > 0 AND pack_qty > 0),
    CONSTRAINT chk_promotion_item_deleted CHECK (deleted IN (0, 1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='买赠规则的门槛商品和赠品';

-- 原规则两列均以基础件计。取现存 SKU 编码并构建两种角色明细。
INSERT INTO catalog_promo_gift_rule_item
    (id, rule_no, item_role, sku_code, quantity, unit_mode, pack_qty, created_by, created_time, updated_by, updated_time)
SELECT ROW_NUMBER() OVER (ORDER BY source.rule_id, source.item_role), source.rule_no, source.item_role, source.sku_code, source.quantity,
       'SINGLE', 1, source.created_by, source.created_time, source.updated_by, source.updated_time
FROM (
    SELECT promo.id AS rule_id, promo.rule_no, 'CONDITION' AS item_role, sku.sku_code, promo.trigger_min_qty AS quantity,
           promo.created_by, promo.created_time, promo.updated_by, promo.updated_time
    FROM catalog_promo_gift_rule promo JOIN catalog_sku sku ON sku.id = promo.trigger_sku_id
    WHERE promo.trigger_min_qty > 0
    UNION ALL
    SELECT promo.id, promo.rule_no, 'GIFT', sku.sku_code, promo.gift_qty,
           promo.created_by, promo.created_time, promo.updated_by, promo.updated_time
    FROM catalog_promo_gift_rule promo JOIN catalog_sku sku ON sku.id = promo.gift_sku_id
    WHERE promo.gift_qty > 0
) AS source;

CREATE TABLE catalog_promo_gift_request (
    id BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    actor_id BIGINT UNSIGNED NOT NULL COMMENT '操作人员工ID，逻辑关联 iam_account.id',
    action VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '写入动作(CREATE、EDIT、DELETE、DEFAULT、STATUS)',
    request_key VARCHAR(128) COLLATE utf8mb4_0900_bin NOT NULL COMMENT '调用方幂等键',
    request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '规范化请求SHA-256摘要',
    result_json JSON NULL COMMENT '同事务记录的成功响应快照',
    revision BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    created_by BIGINT UNSIGNED NOT NULL COMMENT '创建人员工ID',
    created_time DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    updated_by BIGINT UNSIGNED NULL COMMENT '更新人员工ID',
    updated_time DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    deleted TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，完成的幂等记录保留',
    PRIMARY KEY (id),
    UNIQUE KEY uk_promotion_request (actor_id, action, request_key),
    CONSTRAINT chk_promotion_request_deleted CHECK (deleted IN (0, 1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='促销写入请求和幂等结果';
