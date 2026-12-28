-- 续约记录独立授权，不继承全员可见的俱乐部页面权限。
INSERT INTO iam_permission (id, code, name, parent_id, view_key, scope_kind, sort_order)
VALUES (2402, 'hawkClubs.renewals', '查看鹰眼续约记录', 1020, NULL, 'GLOBAL', 20);
