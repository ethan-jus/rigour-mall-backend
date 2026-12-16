-- 多条有效首页设置需运营先确认保留哪条。标量子查询在任何 DDL 前因多行失败。
SET @banner_setting_id = (SELECT id FROM operations_home_setting WHERE deleted = 0);

-- 有自定义权限漂移时同样在 DDL 前停止，不能把动作挂到错误页面或沿用同名授权。
SET @banner_permission_guard = (
    SELECT 1
    UNION ALL
    SELECT 2 WHERE NOT EXISTS (
        SELECT 1 FROM iam_permission
        WHERE id = 1021 AND code = 'banners' AND scope_kind = 'GLOBAL' AND deleted = 0
    ) OR EXISTS (
        SELECT 1 FROM iam_permission
        WHERE id BETWEEN 2251 AND 2256
           OR code IN ('banners.create', 'banners.edit', 'banners.visibility',
                       'banners.reorder', 'banners.delete', 'banners.interval')
    ) OR EXISTS (
        SELECT 1 FROM iam_role_grant WHERE permission_id BETWEEN 2251 AND 2256
    )
);

CREATE UNIQUE INDEX uk_ops_home_singleton ON operations_home_setting ((IF(deleted = 0, 1, NULL)));
INSERT INTO operations_home_setting (id, banner_interval_sec)
SELECT COALESCE(MAX(id), 0) + 1, 5
FROM operations_home_setting
HAVING COUNT(CASE WHEN deleted = 0 THEN 1 END) = 0;

-- 存量记录不猜测目标或首次上架时间。旧版仍可读写原列。
ALTER TABLE operations_banner
    ADD COLUMN subtitle VARCHAR(300) NULL COMMENT '活动副标题',
    ADD COLUMN content MEDIUMTEXT NULL COMMENT '独立活动正文（纯文本、标题和列表）',
    ADD COLUMN image_file_id BIGINT UNSIGNED NULL COMMENT '公桶文件ID，逻辑引用sys_file_object',
    ADD COLUMN category_code VARCHAR(64) NULL COMMENT '公开品类编码',
    ADD COLUMN sale_product_no VARCHAR(40) NULL COMMENT '在售货架编号',
    ADD COLUMN first_enabled_at DATETIME(6) NULL COMMENT '首次确认上架时间（UTC），历史未知为空',
    ADD COLUMN create_request_key BINARY(16) NULL COMMENT '员工新增请求防重键（UUID），历史记录为空',
    ADD UNIQUE KEY uk_ops_banner_create (created_by, create_request_key),
    ADD KEY idx_ops_banner_order (deleted, sort_order, id),
    ADD KEY idx_ops_banner_file (image_file_id, deleted),
    ADD KEY idx_ops_banner_key (image_key(128), deleted);

INSERT INTO iam_permission (id, code, name, parent_id, scope_kind, sort_order) VALUES
    (2251, 'banners.create', '新增首页 Banner', 1021, 'GLOBAL', 10),
    (2252, 'banners.edit', '编辑及替换 Banner 图片', 1021, 'GLOBAL', 20),
    (2253, 'banners.visibility', '上架和下架 Banner', 1021, 'GLOBAL', 30),
    (2254, 'banners.reorder', '调整 Banner 顺序', 1021, 'GLOBAL', 40),
    (2255, 'banners.delete', '删除 Banner', 1021, 'GLOBAL', 50),
    (2256, 'banners.interval', '修改轮播间隔', 1021, 'GLOBAL', 60);

INSERT INTO iam_role_grant (role_id, permission_id, data_scope)
SELECT r.id, p.id, 'ALL'
FROM iam_role r
JOIN iam_role_grant g ON g.role_id = r.id AND g.permission_id = 1021 AND g.data_scope = 'ALL' AND g.deleted = 0
JOIN iam_permission p ON p.parent_id = 1021 AND p.id BETWEEN 2251 AND 2256
WHERE r.code = 'OPERATIONS' AND r.deleted = 0;
