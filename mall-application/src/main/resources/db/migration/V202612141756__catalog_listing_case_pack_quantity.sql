-- 将货架展示的整箱件数与实际售卖单位换算分开。允许旧应用写入时暂时缺少新字段。
ALTER TABLE catalog_listing
    ADD COLUMN case_pack_qty INT NULL COMMENT '货架整箱包含的基础件数，旧记录为空时沿用 SKU 默认箱规' AFTER box_qty,
    ADD CONSTRAINT chk_catalog_listing_case_pack_qty CHECK (case_pack_qty IS NULL OR case_pack_qty >= 1);

UPDATE catalog_listing listing
LEFT JOIN catalog_sku sku ON sku.sku_code = listing.sku_code
SET listing.case_pack_qty = CASE
        WHEN listing.sale_unit_mode = 'CASE' THEN listing.box_qty
        ELSE COALESCE(GREATEST(sku.pieces_per_box, 1), 1)
    END,
    listing.updated_time = listing.updated_time
WHERE listing.case_pack_qty IS NULL;
