-- 在已存在的「在售商品」页面权限下登记按钮，并同步该页面现有运营角色的初始授权。
INSERT INTO `iam_permission` (`id`, `code`, `name`, `parent_id`, `view_key`, `scope_kind`, `sort_order`)
VALUES
    (2018, 'onSale.create', '新增在售商品', 1013, NULL, 'GLOBAL', 0),
    (2019, 'onSale.edit', '编辑在售商品', 1013, NULL, 'GLOBAL', 10),
    (2020, 'onSale.status', '发布、取消发布或停售', 1013, NULL, 'GLOBAL', 20);

INSERT INTO `iam_role_grant` (`role_id`, `permission_id`, `data_scope`)
SELECT operations_role.`id`, permission.`id`, 'ALL'
FROM `iam_role` AS operations_role
JOIN `iam_role_grant` AS existing ON existing.`role_id` = operations_role.`id` AND existing.`permission_id` = 1013
JOIN `iam_permission` AS permission ON permission.`parent_id` = 1013 AND permission.`id` IN (2018, 2019, 2020)
WHERE operations_role.`code` = 'OPERATIONS' AND existing.`data_scope` = 'ALL';
