-- 首页热销权限与表结构。权限占用或漂移时在任何 DDL 前失败。
SET @hot_permission_guard = (
    SELECT 1
    UNION ALL
    SELECT 2 WHERE NOT EXISTS (
        SELECT 1 FROM iam_permission
        WHERE id = 1021 AND code = 'banners' AND scope_kind = 'GLOBAL' AND deleted = 0
    ) OR EXISTS (
        SELECT 1 FROM iam_permission
        WHERE id BETWEEN 2261 AND 2266
           OR code IN ('banners.hot.mode', 'banners.hot.threshold', 'banners.hot.create',
                       'banners.hot.edit', 'banners.hot.visibility', 'banners.hot.delete')
    ) OR EXISTS (
        SELECT 1 FROM iam_role_grant WHERE permission_id BETWEEN 2261 AND 2266
    )
);

-- 模式收敛为 AUTO/MANUAL；旧值不再被接受。默认阈值改为 0（成交 1 单即入榜），此前从未读写。
UPDATE operations_home_setting
SET hot_recommend_mode = 'AUTO'
WHERE hot_recommend_mode NOT IN ('AUTO', 'MANUAL');

UPDATE operations_home_setting
SET default_sales_threshold = 0
WHERE deleted = 0;

ALTER TABLE operations_home_setting
    MODIFY COLUMN hot_recommend_mode VARCHAR(24) NOT NULL DEFAULT 'AUTO' COMMENT '热销推荐模式(AUTO按成交订单数推荐/MANUAL手动配置)',
    MODIFY COLUMN default_sales_threshold INT NOT NULL DEFAULT 0 COMMENT '未单独设置时的默认热销入榜阈值';

ALTER TABLE operations_hot_recommendation
    ADD COLUMN row_no INT NULL COMMENT '手动热销排号（从1开始）' AFTER sort_order,
    ADD COLUMN position TINYINT NULL COMMENT '手动热销每排位置（1左/2右）' AFTER row_no,
    ADD COLUMN start_at DATETIME(6) NULL COMMENT '展示开始时间(UTC)' AFTER position,
    ADD COLUMN end_at DATETIME(6) NULL COMMENT '展示结束时间(UTC)' AFTER start_at,
    ADD COLUMN first_enabled_at DATETIME(6) NULL COMMENT '首次确认生效时间(UTC)，历史未知为空' AFTER enabled,
    ADD COLUMN create_request_key BINARY(16) NULL COMMENT '员工新增请求防重键（UUID），历史记录为空' AFTER updated_by,
    ADD UNIQUE KEY uk_ops_hot_create (created_by, create_request_key),
    ADD KEY idx_ops_hot_schedule (deleted, mode, enabled, row_no, position, start_at),
    MODIFY COLUMN mode VARCHAR(24) NOT NULL DEFAULT 'MANUAL' COMMENT '记录类型(MANUAL手动推荐/THRESHOLD单品阈值)';

-- 旧手动推荐没有排期和排位，不能直接沿用生效标记；先停用，由业务核对后编辑补齐再生效，不补造时间。
UPDATE operations_hot_recommendation
SET enabled = 0
WHERE deleted = 0 AND mode = 'MANUAL' AND enabled = 1
  AND (row_no IS NULL OR position IS NULL OR start_at IS NULL OR end_at IS NULL);

-- 每个在售货架仅保留一条有效阈值配置；逻辑删除后允许重新配置。
CREATE UNIQUE INDEX uk_ops_hot_threshold
    ON operations_hot_recommendation ((IF(deleted = 0 AND mode = 'THRESHOLD', sale_product_no, NULL)));

INSERT INTO iam_permission (id, code, name, parent_id, scope_kind, sort_order) VALUES
    (2261, 'banners.hot.mode', '切换首页热销推荐模式', 1021, 'GLOBAL', 110),
    (2262, 'banners.hot.threshold', '设置首页热销订单数阈值', 1021, 'GLOBAL', 120),
    (2263, 'banners.hot.create', '新增手动热销商品', 1021, 'GLOBAL', 130),
    (2264, 'banners.hot.edit', '编辑手动热销商品', 1021, 'GLOBAL', 140),
    (2265, 'banners.hot.visibility', '生效和下架手动热销商品', 1021, 'GLOBAL', 150),
    (2266, 'banners.hot.delete', '删除手动热销商品', 1021, 'GLOBAL', 160);

INSERT INTO iam_role_grant (role_id, permission_id, data_scope)
SELECT r.id, p.id, 'ALL'
FROM iam_role r
JOIN iam_role_grant g ON g.role_id = r.id AND g.permission_id = 1021 AND g.data_scope = 'ALL' AND g.deleted = 0
JOIN iam_permission p ON p.parent_id = 1021 AND p.id BETWEEN 2261 AND 2266
WHERE r.code = 'OPERATIONS' AND r.deleted = 0;
