-- 仅登记列表按钮的可见权限，不自动分配角色，不改变单据写入能力。
INSERT INTO iam_permission (id, code, name, parent_id, view_key, scope_kind, sort_order) VALUES
    (2316, 'receivables.edit', '编辑订单账款（仅展示）', 1015, NULL, 'GLOBAL', 40),
    (2317, 'receivables.delete', '删除订单账款（仅展示）', 1015, NULL, 'GLOBAL', 50),
    (2318, 'payables.edit', '编辑供应商账款（仅展示）', 1016, NULL, 'GLOBAL', 80),
    (2319, 'payables.delete', '删除供应商账款（仅展示）', 1016, NULL, 'GLOBAL', 90),
    (2320, 'invoiceDone.delete', '删除已开票记录（仅展示）', 1018, NULL, 'GLOBAL', 170);
