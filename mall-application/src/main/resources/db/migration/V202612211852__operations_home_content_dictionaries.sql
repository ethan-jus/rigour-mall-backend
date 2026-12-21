-- 不接管历史孤立字典项。种子冲突时停止升级，禁止覆盖自定义名称和排序。
SET @home_dictionary_guard = (
    SELECT 1
    UNION ALL
    SELECT 2 WHERE EXISTS (
        SELECT 1 FROM sys_dict_item
        WHERE dict_type_id IN (313, 314, 315, 316, 317)
           OR dict_code IN ('operations_notice_status', 'operations_notice_display_phase',
                            'operations_hot_mode', 'operations_hot_status', 'operations_hot_display_phase')
           OR id BETWEEN 31301 AND 31303 OR id BETWEEN 31401 AND 31405
           OR id BETWEEN 31501 AND 31502 OR id BETWEEN 31601 AND 31603 OR id BETWEEN 31701 AND 31706
    ) OR EXISTS (
        SELECT 1 FROM sys_dict_type
        WHERE id IN (313, 314, 315, 316, 317)
           OR dict_code IN ('operations_notice_status', 'operations_notice_display_phase',
                            'operations_hot_mode', 'operations_hot_status', 'operations_hot_display_phase')
    )
);

START TRANSACTION;

INSERT INTO sys_dict_type (id, dict_code, dict_name, enabled, remark) VALUES
    (313, 'operations_notice_status', '首页公告管理状态', 1, '人工发布标记和首次发布记录决定管理状态'),
    (314, 'operations_notice_display_phase', '首页公告展示阶段', 1, '依据发布状态与排期实时计算'),
    (315, 'operations_hot_mode', '首页热销推荐模式', 1, '按成交订单数自动推荐或手动配置两列热销'),
    (316, 'operations_hot_status', '首页热销管理状态', 1, '手动热销配置的人工生效标记'),
    (317, 'operations_hot_display_phase', '首页热销展示阶段', 1, '依据生效状态、排期和商品可用性实时计算');

INSERT INTO sys_dict_item (id, dict_type_id, dict_code, item_code, item_label, sort_order, enabled) VALUES
    (31301, 313, 'operations_notice_status', 'PENDING', '待发布', 10, 1),
    (31302, 313, 'operations_notice_status', 'PUBLISHED', '已发布', 20, 1),
    (31303, 313, 'operations_notice_status', 'OFFLINE', '已下线', 30, 1),
    (31401, 314, 'operations_notice_display_phase', 'PENDING', '尚未发布', 10, 1),
    (31402, 314, 'operations_notice_display_phase', 'SCHEDULED', '未开始', 20, 1),
    (31403, 314, 'operations_notice_display_phase', 'ACTIVE', '展示中', 30, 1),
    (31404, 314, 'operations_notice_display_phase', 'ENDED', '已结束', 40, 1),
    (31405, 314, 'operations_notice_display_phase', 'OFFLINE', '人工停止', 50, 1),
    (31501, 315, 'operations_hot_mode', 'AUTO', '按成交订单数推荐', 10, 1),
    (31502, 315, 'operations_hot_mode', 'MANUAL', '手动配置热销商品', 20, 1),
    (31601, 316, 'operations_hot_status', 'PENDING', '待生效', 10, 1),
    (31602, 316, 'operations_hot_status', 'ENABLED', '已生效', 20, 1),
    (31603, 316, 'operations_hot_status', 'DISABLED', '已下线', 30, 1),
    (31701, 317, 'operations_hot_display_phase', 'PENDING', '尚未生效', 10, 1),
    (31702, 317, 'operations_hot_display_phase', 'DISABLED', '人工停止', 20, 1),
    (31703, 317, 'operations_hot_display_phase', 'SCHEDULED', '未开始', 30, 1),
    (31704, 317, 'operations_hot_display_phase', 'ACTIVE', '展示中', 40, 1),
    (31705, 317, 'operations_hot_display_phase', 'ENDED', '已结束', 50, 1),
    (31706, 317, 'operations_hot_display_phase', 'INVALID', '商品暂不可用', 60, 1);

COMMIT;
