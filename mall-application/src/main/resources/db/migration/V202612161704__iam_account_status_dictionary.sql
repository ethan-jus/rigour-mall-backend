-- 账号登录状态由 IAM 解释，保留已有字典，发现冲突直接停止。
SET @iam_account_status_guard = (
    SELECT 1
    UNION ALL
    SELECT 2 WHERE EXISTS (
        SELECT 1 FROM sys_dict_item
        WHERE dict_type_id = 320 OR dict_code = 'iam_account_status' OR id IN (32001, 32002)
    )
);

START TRANSACTION;

INSERT INTO sys_dict_type (id, dict_code, dict_name, enabled, remark) VALUES
    (320, 'iam_account_status', '系统账号状态', 1, '后台员工账号登录状态，仅可维护名称和排序');

INSERT INTO sys_dict_item (id, dict_type_id, dict_code, item_code, item_label, sort_order, enabled) VALUES
    (32001, 320, 'iam_account_status', 'ENABLED', '启用', 10, 1),
    (32002, 320, 'iam_account_status', 'DISABLED', '停用', 20, 1);

COMMIT;
