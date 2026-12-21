-- 首页公告权限与表结构。权限占用或漂移时在任何 DDL 前失败，不能把动作挂到错误页面或沿用同名授权。
SET @notice_permission_guard = (
    SELECT 1
    UNION ALL
    SELECT 2 WHERE NOT EXISTS (
        SELECT 1 FROM iam_permission
        WHERE id = 1021 AND code = 'banners' AND scope_kind = 'GLOBAL' AND deleted = 0
    ) OR EXISTS (
        SELECT 1 FROM iam_permission
        WHERE id BETWEEN 2257 AND 2260
           OR code IN ('banners.notice.create', 'banners.notice.edit',
                       'banners.notice.visibility', 'banners.notice.delete')
    ) OR EXISTS (
        SELECT 1 FROM iam_role_grant WHERE permission_id BETWEEN 2257 AND 2260
    )
);

ALTER TABLE operations_announcement
    ADD COLUMN status VARCHAR(16) NOT NULL DEFAULT 'PENDING' COMMENT '发布状态(PENDING草稿/PUBLISHED已发布/OFFLINE已下线)' AFTER enabled,
    ADD COLUMN first_published_at DATETIME(6) NULL COMMENT '首次确认发布时间(UTC)，历史未知为空' AFTER status,
    ADD COLUMN create_request_key BINARY(16) NULL COMMENT '员工新增请求防重键（UUID），历史记录为空' AFTER updated_by,
    ADD UNIQUE KEY uk_ops_notice_create (created_by, create_request_key),
    ADD KEY idx_ops_notice_admin (deleted, id),
    MODIFY COLUMN content MEDIUMTEXT NOT NULL COMMENT '公告正文（纯文本，最多20000码点）',
    MODIFY COLUMN title VARCHAR(160) NOT NULL COMMENT '公告标题（最多100码点）',
    MODIFY COLUMN enabled TINYINT(1) NOT NULL DEFAULT 0 COMMENT '发布标记，与status=PUBLISHED同步';

-- 历史行按既有发布标记归类，不补造首次发布时间。
UPDATE operations_announcement
SET status = IF(enabled = 1, 'PUBLISHED', 'PENDING')
WHERE status = 'PENDING';

INSERT INTO iam_permission (id, code, name, parent_id, scope_kind, sort_order) VALUES
    (2257, 'banners.notice.create', '新增首页公告', 1021, 'GLOBAL', 70),
    (2258, 'banners.notice.edit', '编辑首页公告', 1021, 'GLOBAL', 80),
    (2259, 'banners.notice.visibility', '发布和下架首页公告', 1021, 'GLOBAL', 90),
    (2260, 'banners.notice.delete', '删除首页公告', 1021, 'GLOBAL', 100);

INSERT INTO iam_role_grant (role_id, permission_id, data_scope)
SELECT r.id, p.id, 'ALL'
FROM iam_role r
JOIN iam_role_grant g ON g.role_id = r.id AND g.permission_id = 1021 AND g.data_scope = 'ALL' AND g.deleted = 0
JOIN iam_permission p ON p.parent_id = 1021 AND p.id BETWEEN 2257 AND 2260
WHERE r.code = 'OPERATIONS' AND r.deleted = 0;
