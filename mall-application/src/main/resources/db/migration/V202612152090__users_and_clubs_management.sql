-- 02 用户列表 & 03 俱乐部列表：扩展字段、字典种子、默认等级规则与按钮权限

ALTER TABLE `identity_user`
    ADD COLUMN `primary_club_id` BIGINT UNSIGNED NULL COMMENT '默认归属俱乐部ID(运营指定或最近下单归属)' AFTER `remark`,
    ADD COLUMN `source_channel` VARCHAR(64) NOT NULL DEFAULT '瑞盖体育商城小程序' COMMENT '注册来源渠道' AFTER `primary_club_id`,
    ADD KEY `idx_identity_user_club` (`primary_club_id`, `deleted`);

ALTER TABLE `customer_club`
    ADD COLUMN `coord_code` VARCHAR(64) NULL COMMENT '唯一坐标ID（经纬度坐标或外部定位编码）' AFTER `club_code`;

INSERT IGNORE INTO `sys_dict_type` (`id`, `dict_code`, `dict_name`, `enabled`, `remark`) VALUES
    (31, 'user_status', '商城用户状态', 1, '02 用户列表账号状态'),
    (32, 'club_tier', '俱乐部等级档位', 1, '03 俱乐部列表等级档位（对应 customer_club.level_code）');

INSERT IGNORE INTO `sys_dict_item` (`id`, `dict_type_id`, `dict_code`, `item_code`, `item_label`, `sort_order`, `enabled`) VALUES
    (3101, 31, 'user_status', 'ACTIVE', '正常', 10, 1),
    (3102, 31, 'user_status', 'FROZEN', '已冻结', 20, 1),
    (3201, 32, 'club_tier', 'NORMAL', '0 级（默认）', 10, 1),
    (3202, 32, 'club_tier', 'C', 'C 级', 20, 1),
    (3203, 32, 'club_tier', 'B', 'B 级', 30, 1),
    (3204, 32, 'club_tier', 'A', 'A 级', 40, 1);

INSERT IGNORE INTO `customer_club_level_rule`
    (`id`, `rule_version`, `level_code`, `level_name`, `min_completed_amount`, `discount_rate`, `status`, `effective_at`)
VALUES
    (1, 'v1', 'C', 'C 级俱乐部', 10000.00, 0.9500, 'ACTIVE', '2026-01-01 00:00:00.000000'),
    (2, 'v1', 'B', 'B 级俱乐部', 50000.00, 0.9000, 'ACTIVE', '2026-01-01 00:00:00.000000'),
    (3, 'v1', 'A', 'A 级俱乐部', 150000.00, 0.8500, 'ACTIVE', '2026-01-01 00:00:00.000000');

INSERT IGNORE INTO `iam_permission` (`id`, `code`, `name`, `parent_id`, `view_key`, `scope_kind`, `sort_order`) VALUES
    (2291, 'users.edit', '编辑用户信息', 1003, NULL, 'GLOBAL', 10),
    (2292, 'users.status', '冻结 / 解冻用户', 1003, NULL, 'GLOBAL', 20),
    (2293, 'users.export', '导出用户数据', 1003, NULL, 'GLOBAL', 30),
    (2294, 'clubs.create', '新增俱乐部', 1005, NULL, 'GLOBAL', 10),
    (2295, 'clubs.edit', '编辑俱乐部', 1005, NULL, 'GLOBAL', 20),
    (2296, 'clubs.status', '启停俱乐部', 1005, NULL, 'GLOBAL', 30),
    (2297, 'clubs.delete', '删除俱乐部', 1005, NULL, 'GLOBAL', 40),
    (2298, 'clubs.levelConfig', '配置俱乐部等级规则', 1005, NULL, 'GLOBAL', 50);

INSERT IGNORE INTO `iam_role_grant` (`role_id`, `permission_id`, `data_scope`) VALUES
    (1, 2291, 'ALL'), (1, 2292, 'ALL'), (1, 2293, 'ALL'),
    (1, 2294, 'ALL'), (1, 2295, 'ALL'), (1, 2296, 'ALL'), (1, 2297, 'ALL'), (1, 2298, 'ALL'),
    (2, 1003, 'ALL'), (2, 1005, 'ALL'),
    (2, 2291, 'ALL'), (2, 2292, 'ALL'), (2, 2293, 'ALL'),
    (2, 2294, 'ALL'), (2, 2295, 'ALL'), (2, 2296, 'ALL'), (2, 2297, 'ALL'), (2, 2298, 'ALL');
