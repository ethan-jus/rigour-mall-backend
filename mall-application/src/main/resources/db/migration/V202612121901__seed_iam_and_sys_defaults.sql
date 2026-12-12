-- =============================================================================
-- 瑞盖体育商城 · 基础种子数据初始化（内置组织、6 角色、权限目录、动态菜单、字典与客服默认配置）
-- =============================================================================

-- 1. 内置总部授权单元
INSERT INTO `iam_unit` (`id`, `code`, `name`, `kind`, `enabled`) VALUES
    (1, 'HQ', '总部', 'DEPARTMENT', 1);

-- 2. 6 个内置角色
INSERT INTO `iam_role` (`id`, `code`, `name`, `builtin`, `enabled`) VALUES
    (1, 'SUPER_ADMIN', '超级管理员', 1, 1),
    (2, 'OPERATIONS', '运营管理员', 1, 1),
    (3, 'FINANCE', '财务专员', 1, 1),
    (4, 'WAREHOUSE', '仓库管理员', 1, 1),
    (5, 'SALES', '销售专员', 1, 1),
    (6, 'SUPPORT', '客服专员', 1, 1);

-- 3. 页面与按钮权限目录（页面: 1001-1026，按钮: 2001-2017）
INSERT INTO `iam_permission` (`id`, `code`, `name`, `parent_id`, `view_key`, `scope_kind`, `sort_order`) VALUES
    -- 页面级权限
    (1001, 'overview', '综合看板', NULL, 'Workbench', 'PERSONAL', 0),
    (1002, 'mallDataCenter', '商城实时数据中心', NULL, 'MallDataCenter', 'GLOBAL', 10),
    (1003, 'users', '用户列表', NULL, 'Users', 'GLOBAL', 0),
    (1004, 'customerService', '客户服务', NULL, 'Faq', 'GLOBAL', 10),
    (1005, 'clubs', '俱乐部列表', NULL, 'Clubs', 'GLOBAL', 0),
    (1006, 'suppliers', '供应商列表', NULL, 'Suppliers', 'GLOBAL', 0),
    (1007, 'categories', '品类管理', NULL, 'Categories', 'GLOBAL', 10),
    (1008, 'products', '商品列表', NULL, 'Products', 'GLOBAL', 20),
    (1009, 'warehouses', '仓库列表', NULL, 'Warehouses', 'ASSIGNED', 0),
    (1010, 'warehouseDetail', '仓库明细', NULL, 'Warehouse', 'ASSIGNED', 10),
    (1011, 'stockPlans', '备货计划', NULL, 'StockPlans', 'GLOBAL', 0),
    (1012, 'arrivals', '到货情况', NULL, 'Arrivals', 'GLOBAL', 10),
    (1013, 'onSale', '在售商品', NULL, 'OnSale', 'GLOBAL', 0),
    (1014, 'orders', '订单列表', NULL, 'Orders', 'GLOBAL', 0),
    (1015, 'receivables', '订单账款', NULL, 'Receivables', 'GLOBAL', 0),
    (1016, 'payables', '供应商账款', NULL, 'Payables', 'GLOBAL', 10),
    (1017, 'invoicePending', '待开票列表', NULL, 'InvoicePending', 'GLOBAL', 20),
    (1018, 'invoiceDone', '已开票列表', NULL, 'InvoiceDone', 'GLOBAL', 30),
    (1019, 'hawkUsers', '用户状态', NULL, 'HawkUsers', 'GLOBAL', 0),
    (1020, 'hawkClubs', '俱乐部用户', NULL, 'HawkClubs', 'GLOBAL', 10),
    (1021, 'banners', '首页 Banner 设置', NULL, 'Banners', 'GLOBAL', 0),
    (1022, 'accounts', '系统账号管理', NULL, 'Accounts', 'ORG', 0),
    (1023, 'roles', '角色与授权', NULL, 'Roles', 'GLOBAL', 10),
    (1024, 'menus', '菜单管理', NULL, 'Menus', 'GLOBAL', 20),
    (1025, 'logs', '系统操作记录', NULL, 'Audit', 'ORG', 30),
    (1026, 'password', '修改密码', NULL, 'Password', 'PERSONAL', 40),
    -- 按钮级权限
    (2001, 'customerService.create', '新增常见问题', 1004, NULL, 'GLOBAL', 0),
    (2002, 'customerService.visibility', '启停常见问题', 1004, NULL, 'GLOBAL', 10),
    (2003, 'accounts.create', '新增账号', 1022, NULL, 'ASSIGNED', 20),
    (2004, 'accounts.edit', '编辑账号', 1022, NULL, 'ASSIGNED', 30),
    (2005, 'accounts.status', '启用 / 停用', 1022, NULL, 'ASSIGNED', 40),
    (2006, 'accounts.reset', '重置密码', 1022, NULL, 'ASSIGNED', 50),
    (2007, 'accounts.delete', '删除账号', 1022, NULL, 'ASSIGNED', 60),
    (2008, 'accounts.units', '管理部门与仓库', 1022, NULL, 'GLOBAL', 70),
    (2009, 'accounts.export', '导出账号列表', 1022, NULL, 'ORG', 75),
    (2010, 'roles.create', '新增角色', 1023, NULL, 'GLOBAL', 80),
    (2011, 'roles.edit', '编辑角色与授权', 1023, NULL, 'GLOBAL', 90),
    (2012, 'roles.delete', '删除自定义角色', 1023, NULL, 'GLOBAL', 100),
    (2013, 'menus.create', '新增菜单', 1024, NULL, 'GLOBAL', 110),
    (2014, 'menus.edit', '编辑菜单', 1024, NULL, 'GLOBAL', 120),
    (2015, 'menus.delete', '删除菜单', 1024, NULL, 'GLOBAL', 130),
    (2016, 'logs.export', '导出操作记录', 1025, NULL, 'ORG', 140),
    (2017, 'password.change', '修改本人密码', 1026, NULL, 'PERSONAL', 150);

-- 4. 后台动态导航菜单（一级目录: 101-112，二级页面: 201-226）
INSERT INTO `iam_menu` (`id`, `parent_id`, `title`, `icon`, `permission_id`, `route_path`, `source_type`, `sort_order`, `enabled`) VALUES
    (101, NULL, '运营看板', 'dashboard', NULL, NULL, 'STATIC', 10, 1),
    (201, 101, '综合看板', '01', 1001, '/workbench', 'STATIC', 0, 1),
    (202, 101, '商城实时数据中心', '01b', 1002, '/modules/mallDataCenter', 'STATIC', 10, 1),

    (102, NULL, '用户管理', 'users', NULL, NULL, 'STATIC', 20, 1),
    (203, 102, '用户列表', '02', 1003, '/modules/users', 'STATIC', 0, 1),
    (204, 102, '客户服务', '02b', 1004, '/support/faqs', 'STATIC', 10, 1),

    (103, NULL, '俱乐部管理', 'club', NULL, NULL, 'STATIC', 30, 1),
    (205, 103, '俱乐部列表', '03', 1005, '/modules/clubs', 'STATIC', 0, 1),

    (104, NULL, '供应商管理', 'box', NULL, NULL, 'STATIC', 40, 1),
    (206, 104, '供应商列表', '04', 1006, '/modules/suppliers', 'STATIC', 0, 1),
    (207, 104, '品类管理', '05', 1007, '/modules/categories', 'STATIC', 10, 1),
    (208, 104, '商品列表', '06', 1008, '/modules/products', 'STATIC', 20, 1),

    (105, NULL, '仓库管理', 'warehouse', NULL, NULL, 'STATIC', 50, 1),
    (209, 105, '仓库列表', '07', 1009, '/warehouses', 'STATIC', 0, 1),
    (210, 105, '仓库明细', '', 1010, '/warehouses/:warehouseId', 'WAREHOUSES', 10, 1),

    (106, NULL, '备货管理', 'stock', NULL, NULL, 'STATIC', 60, 1),
    (211, 106, '备货计划', '08', 1011, '/modules/stockPlans', 'STATIC', 0, 1),
    (212, 106, '到货情况', '09', 1012, '/modules/arrivals', 'STATIC', 10, 1),

    (107, NULL, '商品管理', 'tag', NULL, NULL, 'STATIC', 70, 1),
    (213, 107, '在售商品', '10', 1013, '/modules/onSale', 'STATIC', 0, 1),

    (108, NULL, '订单管理', 'orders', NULL, NULL, 'STATIC', 80, 1),
    (214, 108, '订单列表', '11', 1014, '/modules/orders', 'STATIC', 0, 1),

    (109, NULL, '财务管理', 'finance', NULL, NULL, 'STATIC', 90, 1),
    (215, 109, '订单账款', '14', 1015, '/modules/receivables', 'STATIC', 0, 1),
    (216, 109, '供应商账款', '15', 1016, '/modules/payables', 'STATIC', 10, 1),
    (217, 109, '待开票列表', '16', 1017, '/modules/invoicePending', 'STATIC', 20, 1),
    (218, 109, '已开票列表', '17', 1018, '/modules/invoiceDone', 'STATIC', 30, 1),

    (110, NULL, '鹰眼设备', 'device', NULL, NULL, 'STATIC', 100, 1),
    (219, 110, '用户状态', '18', 1019, '/modules/hawkUsers', 'STATIC', 0, 1),
    (220, 110, '俱乐部用户', '19', 1020, '/modules/hawkClubs', 'STATIC', 10, 1),

    (111, NULL, '小程序管理', 'mobile', NULL, NULL, 'STATIC', 110, 1),
    (221, 111, '首页 Banner 设置', '21', 1021, '/modules/banners', 'STATIC', 0, 1),

    (112, NULL, '系统管理', 'settings', NULL, NULL, 'STATIC', 120, 1),
    (222, 112, '系统账号管理', '24', 1022, '/system/accounts', 'STATIC', 0, 1),
    (223, 112, '角色与授权', '', 1023, '/system/roles', 'STATIC', 10, 1),
    (224, 112, '菜单管理', '', 1024, '/system/menus', 'STATIC', 20, 1),
    (225, 112, '系统操作记录', '25', 1025, '/system/logs', 'STATIC', 30, 1),
    (226, 112, '修改密码', '26', 1026, '/system/password', 'STATIC', 40, 1);

-- 5. 内置角色默认授权（超级管理员代码侧天然拥有全量 ALL 权限）
INSERT INTO `iam_role_grant` (`role_id`, `permission_id`, `data_scope`) VALUES
    -- OPERATIONS (2)
    (2, 1001, 'SELF'),
    (2, 1026, 'SELF'),
    (2, 2017, 'SELF'),
    (2, 1004, 'ALL'),
    (2, 2001, 'ALL'),
    (2, 2002, 'ALL'),
    (2, 1014, 'ALL'),
    (2, 1013, 'ALL'),
    (2, 1008, 'ALL'),
    (2, 1021, 'ALL'),
    -- FINANCE (3)
    (3, 1001, 'SELF'),
    (3, 1026, 'SELF'),
    (3, 2017, 'SELF'),
    (3, 1015, 'ALL'),
    (3, 1016, 'ALL'),
    (3, 1017, 'ALL'),
    (3, 1018, 'ALL'),
    -- WAREHOUSE (4)
    (4, 1001, 'SELF'),
    (4, 1026, 'SELF'),
    (4, 2017, 'SELF'),
    (4, 1009, 'UNIT'),
    (4, 1010, 'UNIT'),
    -- SALES (5)
    (5, 1001, 'SELF'),
    (5, 1026, 'SELF'),
    (5, 2017, 'SELF'),
    (5, 1005, 'ALL'),
    (5, 1011, 'ALL'),
    -- SUPPORT (6)
    (6, 1001, 'SELF'),
    (6, 1026, 'SELF'),
    (6, 2017, 'SELF'),
    (6, 1004, 'ALL'),
    (6, 2001, 'ALL'),
    (6, 2002, 'ALL');

-- 6. 基础数据字典种子
INSERT INTO `sys_dict_type` (`id`, `dict_code`, `dict_name`, `enabled`, `remark`) VALUES
    (1, 'faq_category', '客服常见问题分类', 1, '客户服务模块 FAQ 分类枚举'),
    (2, 'unit_kind', '组织授权单元类型', 1, '部门与仓库授权单元分类'),
    (3, 'club_level', '俱乐部客户等级', 1, '俱乐部基础等级定义'),
    (4, 'supplier_status', '供应商合作状态', 1, '供应商准入与合作状态');

INSERT INTO `sys_dict_item` (`id`, `dict_type_id`, `dict_code`, `item_code`, `item_label`, `sort_order`, `enabled`) VALUES
    (101, 1, 'faq_category', 'ORDER_PAYMENT', '订单与支付', 10, 1),
    (102, 1, 'faq_category', 'LOGISTICS', '物流与发货', 20, 1),
    (103, 1, 'faq_category', 'AFTERSALE', '售后问题', 30, 1),
    (104, 1, 'faq_category', 'INVOICE', '发票问题', 40, 1),
    (105, 1, 'faq_category', 'CLUB_LEVEL', '俱乐部等级', 50, 1),
    (106, 1, 'faq_category', 'OTHER', '其他问题', 60, 1),
    (201, 2, 'unit_kind', 'DEPARTMENT', '部门', 10, 1),
    (202, 2, 'unit_kind', 'WAREHOUSE', '仓库', 20, 1),
    (301, 3, 'club_level', 'STANDARD', '普通俱乐部', 10, 1),
    (302, 3, 'club_level', 'SILVER', '白银俱乐部', 20, 1),
    (303, 3, 'club_level', 'GOLD', '黄金俱乐部', 30, 1),
    (304, 3, 'club_level', 'STRATEGIC', '战略合作俱乐部', 40, 1),
    (401, 4, 'supplier_status', 'PENDING', '待审核', 10, 1),
    (402, 4, 'supplier_status', 'ACTIVE', '合作中', 20, 1),
    (403, 4, 'supplier_status', 'SUSPENDED', '暂停合作', 30, 1),
    (404, 4, 'supplier_status', 'TERMINATED', '已终止', 40, 1);

-- 7. 客服默认接待配置
INSERT INTO `support_setting` (`id`, `service_hours`, `hotline_phone`, `wechat_contact`, `welcome_message`, `quick_faq_limit`, `auto_close_hours`) VALUES
    (1, '工作日 09:00 - 18:00', '400-000-0000', 'rigour_support', '您好，欢迎联系瑞盖体育商城客服，请问有什么可以帮您？', 3, 72);
