-- 父页面漂移、按钮冲突或存在悬空授权时停止，避免客户签收权限落入错误角色。
SET @customer_acceptance_permission_guard = (
    SELECT 1 UNION ALL
    SELECT 2 WHERE NOT EXISTS (
        SELECT 1 FROM iam_permission
        WHERE id = 1010 AND CAST(code AS BINARY) = 'warehouseDetail' AND parent_id IS NULL
          AND scope_kind = 'ASSIGNED' AND deleted = 0
    ) OR EXISTS (
        SELECT 1 FROM iam_permission WHERE id = 2118 OR code = 'warehouseDetail.accept'
    ) OR EXISTS (
        SELECT 1 FROM iam_role_grant WHERE permission_id = 2118
    )
);

-- 仅登记按钮。客户签收、订单出库和调拨签收分别授权。
INSERT INTO iam_permission (id, code, name, parent_id, scope_kind, sort_order)
VALUES (2118, 'warehouseDetail.accept', '登记客户签收', 1010, 'ASSIGNED', 80);
