-- 不接管历史孤立字典项。种子冲突时停止升级，禁止覆盖自定义名称和排序。
SET @banner_dictionary_guard = (
    SELECT 1
    UNION ALL
    SELECT 2 WHERE EXISTS (
        SELECT 1 FROM sys_dict_item
        WHERE dict_type_id IN (310, 311, 312)
           OR dict_code IN ('operations_banner_status', 'operations_banner_display_phase', 'operations_banner_target_type')
           OR id BETWEEN 31001 AND 31003 OR id BETWEEN 31101 AND 31106 OR id BETWEEN 31201 AND 31203
    )
);

START TRANSACTION;

INSERT INTO sys_dict_type (id, dict_code, dict_name, enabled, remark) VALUES
    (310, 'operations_banner_status', '首页 Banner 管理状态', 1, '运营上架标记和首次上架记录决定管理状态'),
    (311, 'operations_banner_display_phase', '首页 Banner 展示阶段', 1, '依据排期、资料和公开目标实时计算'),
    (312, 'operations_banner_target_type', '首页 Banner 跳转类型', 1, '活动详情底部按钮的目标类型');

INSERT INTO sys_dict_item (id, dict_type_id, dict_code, item_code, item_label, sort_order, enabled) VALUES
    (31001, 310, 'operations_banner_status', 'PENDING', '待上架', 10, 1),
    (31002, 310, 'operations_banner_status', 'ENABLED', '已上架', 20, 1),
    (31003, 310, 'operations_banner_status', 'DISABLED', '已下架', 30, 1),
    (31101, 311, 'operations_banner_display_phase', 'PENDING', '尚未发布', 10, 1),
    (31102, 311, 'operations_banner_display_phase', 'SCHEDULED', '未开始', 20, 1),
    (31103, 311, 'operations_banner_display_phase', 'ACTIVE', '展示中', 30, 1),
    (31104, 311, 'operations_banner_display_phase', 'ENDED', '已结束', 40, 1),
    (31105, 311, 'operations_banner_display_phase', 'INVALID', '暂不可用', 50, 1),
    (31106, 311, 'operations_banner_display_phase', 'DISABLED', '人工停止', 60, 1),
    (31201, 312, 'operations_banner_target_type', 'ALL_CATEGORIES', '全部品类', 10, 1),
    (31202, 312, 'operations_banner_target_type', 'CATEGORY', '指定品类', 20, 1),
    (31203, 312, 'operations_banner_target_type', 'LISTING', '在售商品', 30, 1);

COMMIT;
