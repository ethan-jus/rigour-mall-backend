-- 仅增加销售结案权限目录。防止复用历史授权或误挂父菜单，不给任何角色赋权。
SET @afs_closure_guard = (
    SELECT 1 UNION ALL
    SELECT 2 WHERE NOT EXISTS (
        SELECT 1 FROM iam_permission WHERE id = 1014 AND CAST(code AS BINARY) = 'orders'
            AND scope_kind = 'GLOBAL' AND parent_id IS NULL AND deleted = 0
    ) OR EXISTS (
        SELECT 1 FROM iam_permission WHERE id = 28108 OR code = 'orders.afterSaleClose'
    ) OR EXISTS (SELECT 1 FROM iam_role_grant WHERE permission_id = 28108)
);

INSERT INTO iam_permission (id, code, name, parent_id, scope_kind, sort_order)
VALUES (28108, 'orders.afterSaleClose', '销售登记换货签收与售后结案', 1014, 'GLOBAL', 150);
