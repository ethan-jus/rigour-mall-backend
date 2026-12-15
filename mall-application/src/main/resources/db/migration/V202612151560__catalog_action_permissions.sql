-- 在售页面读取权限不再隐含导出、导入和促销设置，新增操作分别在权限管理配置。
INSERT INTO iam_permission (id,code,name,parent_id,view_key,scope_kind,sort_order) VALUES
    (2037,'onSale.export','导出在售商品',1013,NULL,'GLOBAL',40),
    (2038,'onSale.import','下载模板及批量导入在售商品',1013,NULL,'GLOBAL',50),
    (2039,'onSale.promotions','管理在售促销规则',1013,NULL,'GLOBAL',60);
INSERT INTO iam_role_grant (role_id,permission_id,data_scope)
SELECT r.id,p.id,'ALL' FROM iam_role r
JOIN iam_role_grant g ON g.role_id=r.id AND g.permission_id=1013 AND g.data_scope='ALL'
JOIN iam_permission p ON p.id IN (2037,2038,2039) AND p.parent_id=1013
WHERE r.code='OPERATIONS';
