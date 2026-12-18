-- 03 俱乐部批量操作。只登记权限，不为普通角色新增授权。
SET @clubs_workbook_permission_guard = (
    SELECT 1 UNION ALL
    SELECT 2 WHERE NOT EXISTS (
        SELECT 1 FROM iam_permission
        WHERE id = 1005 AND CAST(code AS BINARY) = 'clubs' AND parent_id IS NULL
          AND scope_kind = 'GLOBAL' AND deleted = 0
    ) OR EXISTS (
        SELECT 1 FROM iam_permission WHERE id IN (2398, 2399) OR code IN ('clubs.import', 'clubs.export')
    ) OR EXISTS (
        SELECT 1 FROM iam_role_grant WHERE permission_id IN (2398, 2399)
    )
);

INSERT INTO iam_permission (id, code, name, parent_id, view_key, scope_kind, sort_order)
VALUES (2398, 'clubs.import', '导出俱乐部模板及批量导入', 1005, NULL, 'GLOBAL', 60),
       (2399, 'clubs.export', '导出俱乐部列表', 1005, NULL, 'GLOBAL', 70);
