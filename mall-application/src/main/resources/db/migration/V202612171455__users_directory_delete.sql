-- 02 用户列表。先核对父页面与按钮编号，防止历史孤立授权意外生效。
SET @users_delete_permission_guard = (
    SELECT 1 UNION ALL
    SELECT 2 WHERE NOT EXISTS (
        SELECT 1 FROM iam_permission
        WHERE id = 1003 AND CAST(code AS BINARY) = 'users' AND parent_id IS NULL
          AND scope_kind = 'GLOBAL' AND deleted = 0
    ) OR EXISTS (
        SELECT 1 FROM iam_permission WHERE id = 2299 OR code = 'users.delete'
    ) OR EXISTS (
        SELECT 1 FROM iam_role_grant WHERE permission_id = 2299
    )
);

-- 后台档案移除和小程序登录身份分开。存量用户默认可见。
ALTER TABLE identity_user
    ADD COLUMN directory_deleted_at DATETIME(6) NULL COMMENT '02 用户档案从后台列表移除的时间（UTC）',
    ADD KEY idx_identity_user_directory (deleted, directory_deleted_at, created_at, id);

-- 仅登记按钮，不为已有普通角色新增授权。
INSERT INTO iam_permission (id, code, name, parent_id, view_key, scope_kind, sort_order)
VALUES (2299, 'users.delete', '删除用户', 1003, NULL, 'GLOBAL', 40);
