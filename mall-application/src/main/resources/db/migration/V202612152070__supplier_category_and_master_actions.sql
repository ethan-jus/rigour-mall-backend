-- 保留历史名称，重名和找不到的品类留待人工确认。
ALTER TABLE supply_supplier
    ADD COLUMN main_category_code VARCHAR(64) NULL AFTER main_category_name,
    ADD INDEX idx_supplier_main_category (main_category_code, deleted);

UPDATE supply_supplier s
JOIN (SELECT name, MIN(code) AS code FROM catalog_category WHERE deleted = 0
      GROUP BY name HAVING COUNT(*) = 1) c ON c.name = s.main_category_name
SET s.main_category_code = c.code
WHERE s.deleted = 0 AND s.main_category_code IS NULL;

INSERT INTO iam_permission (id, code, name, parent_id, view_key, scope_kind, sort_order) VALUES
    (2231, 'suppliers.import', '批量导入供应商', 1006, NULL, 'GLOBAL', 50),
    (2232, 'suppliers.export', '导出供应商列表', 1006, NULL, 'GLOBAL', 60),
    (2233, 'categories.import', '批量导入品类', 1007, NULL, 'GLOBAL', 50),
    (2234, 'categories.export', '导出品类列表', 1007, NULL, 'GLOBAL', 60),
    (2235, 'products.import', '批量导入商品', 1008, NULL, 'GLOBAL', 50),
    (2236, 'products.export', '导出商品列表', 1008, NULL, 'GLOBAL', 60);
