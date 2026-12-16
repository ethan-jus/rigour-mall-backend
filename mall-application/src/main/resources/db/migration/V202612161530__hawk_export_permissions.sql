-- 仅登记按钮。沿用页面权限，普通角色需分别授权，不改变已有角色或台球档案。
INSERT INTO iam_permission (id, code, name, parent_id, view_key, scope_kind, sort_order) VALUES
    (2400, 'hawkClubs.export', '导出鹰眼俱乐部', 1020, NULL, 'GLOBAL', 10),
    (2401, 'hawkUsers.export', '导出鹰眼用户状态', 1019, NULL, 'GLOBAL', 10);
