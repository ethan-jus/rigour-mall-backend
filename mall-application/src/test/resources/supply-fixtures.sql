INSERT IGNORE INTO catalog_category (id, code, name, status, published)
VALUES (8100, 'CHECK', '验证品类', 'ENABLED', 1);
INSERT IGNORE INTO catalog_spu (id, code, name, category_code, master_status)
VALUES (8110, 'CHECK-GOODS', '验证商品', 'CHECK', 'ACTIVE');
INSERT IGNORE INTO catalog_sku (id, product_code, sku_code, spec_summary, base_price, pieces_per_box)
VALUES (8101, 'CHECK-GOODS', 'CHECK-A', '标准装', 10, 12), (8102, 'CHECK-GOODS', 'CHECK-B', '小包装', 10, 10);
