-- 保留历史访问地址，货架图片和促销明细继续使用正式业务编号。
ALTER TABLE catalog_listing
    ADD COLUMN legacy_sale_product_no VARCHAR(40) NULL COMMENT '迁移前的在售编号，旧链接及写入重试时兼容',
    ADD UNIQUE KEY uk_listing_legacy_sale_product_no (legacy_sale_product_no);

ALTER TABLE catalog_promo_gift_rule
    ADD COLUMN legacy_rule_no VARCHAR(64) NULL COMMENT '迁移前的促销规则编号，旧链接及写入重试时兼容',
    ADD UNIQUE KEY uk_promotion_legacy_rule_no (legacy_rule_no);

CREATE TABLE catalog_business_sequence (
    id BIGINT UNSIGNED NOT NULL COMMENT '流水控制记录主键',
    sequence_code VARCHAR(32) NOT NULL COMMENT '流水业务编码，LISTING 货架、PRODUCT_GIFT 普通买赠',
    `last_value` BIGINT UNSIGNED NOT NULL COMMENT '已分配的最大流水值，0 表示尚未分配',
    revision BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    created_by BIGINT UNSIGNED NULL COMMENT '创建人员工 ID，迁移初始化时为空',
    created_time DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    updated_by BIGINT UNSIGNED NULL COMMENT '最后分配流水的员工 ID',
    updated_time DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    deleted TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，1 已删除、0 有效',
    PRIMARY KEY (id),
    UNIQUE KEY uk_catalog_business_sequence_code (sequence_code),
    CONSTRAINT chk_catalog_business_sequence_deleted CHECK (deleted IN (0, 1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='商品管理业务编号流水控制';

CREATE TEMPORARY TABLE listing_prototype_number_map (
    id BIGINT UNSIGNED PRIMARY KEY,
    previous_no VARCHAR(40) NOT NULL UNIQUE,
    current_no VARCHAR(40) NOT NULL UNIQUE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TEMPORARY TABLE promotion_prototype_number_map (
    id BIGINT UNSIGNED PRIMARY KEY,
    previous_no VARCHAR(64) NOT NULL UNIQUE,
    current_no VARCHAR(64) NOT NULL UNIQUE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

START TRANSACTION;

-- 归档的已分配流水也不重新使用。初始化保留已有符合规范数字编号的最大流水。
INSERT INTO catalog_business_sequence (id, sequence_code, `last_value`, created_time, updated_time)
SELECT 1, 'PRODUCT_GIFT', COALESCE(MAX(CASE
    WHEN REGEXP_LIKE(rule_no, '^PR-[0-9]{1,19}$', 'c') THEN CAST(SUBSTRING(rule_no, 4) AS UNSIGNED)
    ELSE NULL
END), 0), UTC_TIMESTAMP(6), UTC_TIMESTAMP(6)
FROM catalog_promo_gift_rule
UNION ALL
SELECT 2, 'LISTING', COALESCE(MAX(CASE
    WHEN REGEXP_LIKE(sale_product_no, '^SAL-[0-9]{13}-[1-9][0-9]{0,18}$', 'c')
        THEN CAST(SUBSTRING_INDEX(sale_product_no, '-', -1) AS UNSIGNED)
    ELSE NULL
END), 0), UTC_TIMESTAMP(6), UTC_TIMESTAMP(6)
FROM catalog_listing;

-- created_time 是 UTC 的 DATETIME，直接做差避免依赖 Flyway 连接的会话时区。
INSERT INTO listing_prototype_number_map (id, previous_no, current_no)
SELECT ranked.id, ranked.sale_product_no,
       CONCAT('SAL-', TIMESTAMPDIFF(MICROSECOND, '1970-01-01 00:00:00', ranked.created_time) DIV 1000,
              '-', ranked.allocated_number)
FROM (
    SELECT listing.id, listing.sale_product_no, listing.created_time,
           seq.`last_value` + ROW_NUMBER() OVER (ORDER BY listing.created_time, listing.id) AS allocated_number
    FROM catalog_listing listing
    JOIN catalog_business_sequence AS seq ON seq.sequence_code = 'LISTING'
    WHERE NOT REGEXP_LIKE(listing.sale_product_no, '^SAL-[0-9]{13}-[1-9][0-9]{0,18}$', 'c')
) AS ranked;

-- 普通规则按创建顺序编号，最少三位。流水超过三位时保留全部数字。
INSERT INTO promotion_prototype_number_map (id, previous_no, current_no)
SELECT ranked.id, ranked.rule_no, CONCAT('PR-', LPAD(ranked.allocated_number, GREATEST(3, LENGTH(ranked.allocated_number)), '0'))
FROM (
    SELECT rule.id, rule.rule_no,
           seq.`last_value` + ROW_NUMBER() OVER (ORDER BY rule.created_time, rule.id) AS allocated_number
    FROM catalog_promo_gift_rule rule
    JOIN catalog_business_sequence AS seq ON seq.sequence_code = 'PRODUCT_GIFT'
    WHERE rule.rule_type = 'PRODUCT_GIFT'
      AND NOT REGEXP_LIKE(rule.rule_no, '^PR-[0-9]{3,19}$', 'c')
) AS ranked;

-- 原型未给默认设置编码。正式环境以渠道固定编号区分，并保留已删除记录的独立身份。
INSERT INTO promotion_prototype_number_map (id, previous_no, current_no)
SELECT default_code.id, default_code.rule_no, default_code.allocated_number
FROM (
    SELECT id, rule_no, CONCAT('PR-DEFAULT-', channel_code, IF(deleted = 1, CONCAT('-', id), '')) AS allocated_number
    FROM catalog_promo_gift_rule
    WHERE rule_type = 'DEFAULT_GIFT'
) AS default_code
WHERE BINARY default_code.rule_no <> BINARY default_code.allocated_number;

UPDATE catalog_business_sequence AS seq
SET `last_value` = COALESCE((
    SELECT MAX(CAST(SUBSTRING(mapped.current_no, 4) AS UNSIGNED))
    FROM promotion_prototype_number_map mapped
    WHERE REGEXP_LIKE(mapped.current_no, '^PR-[0-9]{3,19}$', 'c')
), seq.`last_value`), updated_time = seq.updated_time
WHERE seq.sequence_code = 'PRODUCT_GIFT';

UPDATE catalog_business_sequence AS seq
SET `last_value` = COALESCE((
    SELECT MAX(CAST(SUBSTRING_INDEX(mapped.current_no, '-', -1) AS UNSIGNED))
    FROM listing_prototype_number_map mapped
), seq.`last_value`), updated_time = seq.updated_time
WHERE seq.sequence_code = 'LISTING';

UPDATE catalog_listing listing
JOIN listing_prototype_number_map mapped ON mapped.id = listing.id
SET listing.legacy_sale_product_no = mapped.previous_no,
    listing.sale_product_no = mapped.current_no,
    listing.updated_time = listing.updated_time;

UPDATE catalog_listing_image image
JOIN listing_prototype_number_map mapped ON mapped.id = image.listing_id
SET image.sale_product_no = mapped.current_no,
    image.updated_time = image.updated_time;

UPDATE catalog_listing_request receipt
JOIN listing_prototype_number_map mapped ON mapped.previous_no = JSON_UNQUOTE(JSON_EXTRACT(receipt.result_json, '$.saleProductNo'))
SET receipt.result_json = JSON_SET(receipt.result_json, '$.saleProductNo', mapped.current_no),
    receipt.updated_time = receipt.updated_time;

UPDATE catalog_promo_gift_rule rule
JOIN promotion_prototype_number_map mapped ON mapped.id = rule.id
SET rule.legacy_rule_no = mapped.previous_no,
    rule.rule_no = mapped.current_no,
    rule.updated_time = rule.updated_time;

UPDATE catalog_promo_gift_rule_item item
JOIN promotion_prototype_number_map mapped ON mapped.previous_no = item.rule_no
SET item.rule_no = mapped.current_no,
    item.updated_time = item.updated_time;

UPDATE catalog_promo_gift_request receipt
JOIN promotion_prototype_number_map mapped ON mapped.previous_no = JSON_UNQUOTE(JSON_EXTRACT(receipt.result_json, '$.ruleNo'))
SET receipt.result_json = JSON_SET(receipt.result_json, '$.ruleNo', mapped.current_no),
    receipt.updated_time = receipt.updated_time;

UPDATE catalog_promo_gift_request receipt
JOIN promotion_prototype_number_map mapped ON mapped.previous_no = JSON_UNQUOTE(JSON_EXTRACT(receipt.result_json, '$.result.ruleNo'))
SET receipt.result_json = JSON_SET(receipt.result_json, '$.result.ruleNo', mapped.current_no),
    receipt.updated_time = receipt.updated_time;

UPDATE catalog_promo_gift_request receipt
JOIN promotion_prototype_number_map mapped ON mapped.previous_no = JSON_UNQUOTE(JSON_EXTRACT(receipt.result_json, '$.data.ruleNo'))
SET receipt.result_json = JSON_SET(receipt.result_json, '$.data.ruleNo', mapped.current_no),
    receipt.updated_time = receipt.updated_time;

COMMIT;

DROP TEMPORARY TABLE listing_prototype_number_map, promotion_prototype_number_map;
