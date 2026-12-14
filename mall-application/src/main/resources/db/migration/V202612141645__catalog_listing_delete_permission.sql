-- 未发布草稿的删除权限与新增、编辑及上下架权限分别控制。
INSERT INTO `iam_permission` (`id`, `code`, `name`, `parent_id`, `view_key`, `scope_kind`, `sort_order`)
VALUES (2021, 'onSale.delete', '删除在售商品草稿', 1013, NULL, 'GLOBAL', 30);

INSERT INTO `iam_role_grant` (`role_id`, `permission_id`, `data_scope`)
SELECT operations_role.`id`, 2021, 'ALL'
FROM `iam_role` AS operations_role
JOIN `iam_role_grant` AS existing ON existing.`role_id` = operations_role.`id` AND existing.`permission_id` = 1013
WHERE operations_role.`code` = 'OPERATIONS' AND existing.`data_scope` = 'ALL';

ALTER TABLE `catalog_listing_request`
    MODIFY COLUMN `action` VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL
        COMMENT '写入动作(CREATE新增/UPDATE编辑/STATUS发布状态/DELETE删除/IMPORT导入)';
