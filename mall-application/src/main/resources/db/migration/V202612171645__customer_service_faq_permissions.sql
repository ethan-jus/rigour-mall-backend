-- 02B 常见问题维护。只登记权限，不为普通角色新增授权。
SET @faq_permission_guard = (
    SELECT 1 UNION ALL
    SELECT 2 WHERE NOT EXISTS (
        SELECT 1 FROM iam_permission
        WHERE id = 1004 AND CAST(code AS BINARY) = 'customerService' AND parent_id IS NULL
          AND scope_kind = 'GLOBAL' AND deleted = 0
    ) OR EXISTS (
        SELECT 1 FROM iam_permission WHERE id IN (2098, 2099) OR code IN ('customerService.edit', 'customerService.delete')
    ) OR EXISTS (
        SELECT 1 FROM iam_role_grant WHERE permission_id IN (2098, 2099)
    )
);

INSERT INTO iam_permission (id, code, name, parent_id, view_key, scope_kind, sort_order)
VALUES (2098, 'customerService.edit', '编辑常见问题', 1004, NULL, 'GLOBAL', 30),
       (2099, 'customerService.delete', '删除常见问题', 1004, NULL, 'GLOBAL', 40);
