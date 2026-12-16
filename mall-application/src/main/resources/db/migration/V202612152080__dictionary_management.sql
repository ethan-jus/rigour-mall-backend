-- 使用独立菜单及动作授权，现有普通角色由管理员按需分配。
INSERT INTO iam_permission (id, code, name, parent_id, view_key, scope_kind, sort_order) VALUES
(1080,'dictionaries','数据字典',NULL,'Dictionaries','GLOBAL',25),
(2281,'dictionaries.create','新增字典和字典项',1080,NULL,'GLOBAL',10),
(2282,'dictionaries.edit','编辑字典和字典项',1080,NULL,'GLOBAL',20),
(2283,'dictionaries.status','启停字典和字典项',1080,NULL,'GLOBAL',30);
INSERT INTO iam_menu (id,parent_id,title,icon,permission_id,route_path,source_type,sort_order,enabled)
VALUES (280,112,'数据字典','',1080,'/system/dictionaries','STATIC',25,1);

INSERT INTO sys_dict_type (id,dict_code,dict_name,enabled,remark)
VALUES (23,'supplier_cert_type','供应商证照类型',1,'供应商资质证照分类');
INSERT INTO sys_dict_item (id,dict_type_id,dict_code,item_code,item_label,sort_order,enabled) VALUES
(2301,23,'supplier_cert_type','LICENSE','营业执照',10,1),
(2302,23,'supplier_cert_type','OTHER','其他',90,1);
-- 已有商品使用的计量单位，保留原业务值。
INSERT INTO sys_dict_item (id,dict_type_id,dict_code,item_code,item_label,sort_order,enabled)
SELECT 2009,20,'product_unit','条','条',90,1
WHERE NOT EXISTS (SELECT 1 FROM sys_dict_item WHERE dict_code='product_unit' AND item_code='条' AND deleted=0);

-- 既有供应商状态种子与实际业务枚举对齐，不修改档案状态。
UPDATE sys_dict_item SET item_code=CASE item_code
    WHEN 'PENDING' THEN 'PENDING_REVIEW' WHEN 'ACTIVE' THEN 'COOPERATING' WHEN 'SUSPENDED' THEN 'PAUSED' END,
    version=version+1
WHERE dict_code='supplier_status' AND item_code IN ('PENDING','ACTIVE','SUSPENDED') AND deleted=0;
UPDATE sys_dict_item
SET ext_json=JSON_SET(COALESCE(ext_json,JSON_OBJECT()),'$.days',CASE id WHEN 1601 THEN 30 WHEN 1603 THEN 60 ELSE 0 END),
    version=version+1
WHERE dict_code='settlement_mode' AND id IN (1601,1602,1603,1604) AND deleted=0;
