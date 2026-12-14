-- 保留两代历史地址。MySQL 的表结构变更隐式提交，以下数据改号与关联更新用同一事务。
ALTER TABLE catalog_listing
    ADD COLUMN previous_sale_product_no VARCHAR(40) NULL
        COMMENT '改为单一毫秒在售编号前使用的带流水后缀编号' AFTER legacy_sale_product_no,
    ADD UNIQUE KEY uk_listing_previous_sale_product_no (previous_sale_product_no);

START TRANSACTION;

-- 已发布及软删除记录的规范号和可解析别名始终保留。无冲突时保留旧编号中的毫秒值。
WITH legacy_numbered AS (
    SELECT id, sale_product_no AS old_number,
           CAST(SUBSTRING(sale_product_no, 5, 13) AS UNSIGNED) AS old_millis,
           ROW_NUMBER() OVER (PARTITION BY SUBSTRING(sale_product_no, 5, 13) ORDER BY id) AS rank_in_millis
    FROM catalog_listing
    WHERE REGEXP_LIKE(sale_product_no, '^SAL-[0-9]{13}-[1-9][0-9]{0,18}$', 'i')
), reserved_millis AS (
    SELECT CAST(SUBSTRING(sale_product_no, 5) AS UNSIGNED) AS millis
    FROM catalog_listing
    WHERE REGEXP_LIKE(sale_product_no, '^SAL-[0-9]{13}$', 'i')
    UNION DISTINCT
    SELECT CAST(SUBSTRING(legacy_sale_product_no, 5) AS UNSIGNED)
    FROM catalog_listing
    WHERE REGEXP_LIKE(legacy_sale_product_no, '^SAL-[0-9]{13}$', 'i')
), classified AS (
    SELECT numbered.id, numbered.old_number, numbered.old_millis,
           (numbered.rank_in_millis = 1 AND reserved.millis IS NULL) AS keep_old_millis
    FROM legacy_numbered numbered
    LEFT JOIN reserved_millis reserved ON reserved.millis = numbered.old_millis
), allocation_floor AS (
    SELECT GREATEST(COALESCE((SELECT MAX(old_millis) FROM legacy_numbered), 0),
                    COALESCE((SELECT MAX(millis) FROM reserved_millis), 0)) AS millis
), mapped AS (
    SELECT classified.id, classified.old_number,
           CASE WHEN classified.keep_old_millis THEN classified.old_millis
                ELSE allocation_floor.millis + SUM(NOT classified.keep_old_millis) OVER (
                    ORDER BY classified.old_millis, classified.id ROWS UNBOUNDED PRECEDING)
           END AS new_millis
    FROM classified
    CROSS JOIN allocation_floor
)
UPDATE catalog_listing listing
JOIN mapped ON mapped.id = listing.id
SET listing.previous_sale_product_no = mapped.old_number,
    listing.sale_product_no = CASE
        WHEN mapped.new_millis <= 9999999999999 THEN CONCAT('SAL-', LPAD(mapped.new_millis, 13, '0'))
        ELSE NULL
    END,
    listing.updated_time = listing.updated_time;

-- 以旧业务编号重连所有图片（含软删）及已完成的幂等响应，保留快照的版本、状态和其他字段。
UPDATE catalog_listing_image image
JOIN catalog_listing listing ON listing.previous_sale_product_no = image.sale_product_no
SET image.sale_product_no = listing.sale_product_no,
    image.updated_time = image.updated_time;

UPDATE catalog_listing_request receipt
JOIN catalog_listing listing
    ON listing.previous_sale_product_no = JSON_UNQUOTE(JSON_EXTRACT(receipt.result_json, '$.saleProductNo'))
SET receipt.result_json = JSON_SET(receipt.result_json, '$.saleProductNo', listing.sale_product_no),
    receipt.updated_time = receipt.updated_time;

-- LISTING 的旧末位流水与新毫秒号段是不同量纲，高水位改用所有占用的 13 位毫秒值。
UPDATE catalog_business_sequence sequence
CROSS JOIN (
    SELECT COALESCE(MAX(CAST(SUBSTRING(occupied.number, 5) AS UNSIGNED)), 0) AS max_millis
    FROM (
        SELECT sale_product_no AS number
        FROM catalog_listing
        WHERE REGEXP_LIKE(sale_product_no, '^SAL-[0-9]{13}$', 'i')
        UNION ALL
        SELECT legacy_sale_product_no
        FROM catalog_listing
        WHERE REGEXP_LIKE(legacy_sale_product_no, '^SAL-[0-9]{13}$', 'i')
    ) occupied
) high_water
SET sequence.`last_value` = high_water.max_millis,
    sequence.updated_time = sequence.updated_time
WHERE sequence.sequence_code = 'LISTING';

COMMIT;
