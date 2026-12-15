-- 04 供应商 / 05 品类 / 06 商品主数据公共数据字典种子 & 供应商可供商品字段补齐
-- 彻底消除前端硬编码下拉选项，所有业务字典由 sys_dict_type / sys_dict_item 统一驱动

INSERT IGNORE INTO `sys_dict_type` (`id`, `dict_code`, `dict_name`, `enabled`, `remark`) VALUES
    (11, 'supplier_type', '供应商类型', 1, '04 供应商档案类型分类'),
    (12, 'supplier_level', '供应商等级', 1, '04 供应商分级评定'),
    (13, 'supplier_industry', '供应商所属行业', 1, '04 供应商行业归属'),
    (14, 'supplier_source', '供应商来源渠道', 1, '04 供应商引入来源'),
    (15, 'supplier_contact_type', '供应商联系人类型', 1, '04 供应商联系人岗位分类'),
    (16, 'settlement_mode', '供应商结算方式', 1, '04 供应商默认结算周期'),
    (17, 'invoice_type', '发票类型', 1, '04 供应商开票类型'),
    (18, 'tax_rate', '适用税率', 1, '04 供应商 / 06 商品适用税率'),
    (19, 'delivery_mode', '交付方式', 1, '04 供应商供货交付方式'),
    (20, 'product_unit', '商品主计量单位', 1, '06 商品主档基本计量单位'),
    (21, 'product_aux_unit', '商品辅助计量单位', 1, '06 商品主档箱规辅助单位'),
    (22, 'sale_uom', 'SKU 销售计量模式', 1, '06 商品 SKU 销售单位模式');

INSERT IGNORE INTO `sys_dict_item` (`id`, `dict_type_id`, `dict_code`, `item_code`, `item_label`, `sort_order`, `enabled`) VALUES
    (1101, 11, 'supplier_type', '生产制造商', '生产制造商', 10, 1),
    (1102, 11, 'supplier_type', '品牌代理商', '品牌代理商', 20, 1),
    (1103, 11, 'supplier_type', '贸易经销商', '贸易经销商', 30, 1),
    (1104, 11, 'supplier_type', 'OEM 代工厂', 'OEM 代工厂', 40, 1),

    (1201, 12, 'supplier_level', '战略供应商', '战略供应商', 10, 1),
    (1202, 12, 'supplier_level', '核心供应商', '核心供应商', 20, 1),
    (1203, 12, 'supplier_level', '普通供应商', '普通供应商', 30, 1),
    (1204, 12, 'supplier_level', '备选供应商', '备选供应商', 40, 1),

    (1301, 13, 'supplier_industry', '体育用品制造', '体育用品制造', 10, 1),
    (1302, 13, 'supplier_industry', '智能硬件', '智能硬件', 20, 1),
    (1303, 13, 'supplier_industry', '纺织制造', '纺织制造', 30, 1),
    (1304, 13, 'supplier_industry', '光学设备', '光学设备', 40, 1),
    (1305, 13, 'supplier_industry', '其他', '其他', 90, 1),

    (1401, 14, 'supplier_source', '行业展会', '行业展会', 10, 1),
    (1402, 14, 'supplier_source', '平台招商', '平台招商', 20, 1),
    (1403, 14, 'supplier_source', '供应商自荐', '供应商自荐', 30, 1),
    (1404, 14, 'supplier_source', '战略合作', '战略合作', 40, 1),

    (1501, 15, 'supplier_contact_type', '业务联系人', '业务联系人', 10, 1),
    (1502, 15, 'supplier_contact_type', '售后联系人', '售后联系人', 20, 1),
    (1503, 15, 'supplier_contact_type', '财务联系人', '财务联系人', 30, 1),
    (1504, 15, 'supplier_contact_type', '技术联系人', '技术联系人', 40, 1),

    (1601, 16, 'settlement_mode', '月结 30 天', '月结 30 天', 10, 1),
    (1602, 16, 'settlement_mode', '款到发货', '款到发货', 20, 1),
    (1603, 16, 'settlement_mode', '月结 60 天', '月结 60 天', 30, 1),
    (1604, 16, 'settlement_mode', '货到付款', '货到付款', 40, 1),

    (1701, 17, 'invoice_type', '增值税专用发票', '增值税专用发票', 10, 1),
    (1702, 17, 'invoice_type', '增值税普通发票', '增值税普通发票', 20, 1),

    (1801, 18, 'tax_rate', '13%', '13%', 10, 1),
    (1802, 18, 'tax_rate', '9%', '9%', 20, 1),
    (1803, 18, 'tax_rate', '6%', '6%', 30, 1),
    (1804, 18, 'tax_rate', '免税', '免税', 40, 1),

    (1901, 19, 'delivery_mode', '供应商送货', '供应商送货', 10, 1),
    (1902, 19, 'delivery_mode', '自提', '自提', 20, 1),
    (1903, 19, 'delivery_mode', '第三方物流', '第三方物流', 30, 1),

    (2001, 20, 'product_unit', '个', '个', 10, 1),
    (2002, 20, 'product_unit', '件', '件', 20, 1),
    (2003, 20, 'product_unit', '台', '台', 30, 1),
    (2004, 20, 'product_unit', '套', '套', 40, 1),
    (2005, 20, 'product_unit', '卷', '卷', 50, 1),
    (2006, 20, 'product_unit', '盒', '盒', 60, 1),
    (2007, 20, 'product_unit', '支', '支', 70, 1),
    (2008, 20, 'product_unit', '张', '张', 80, 1),

    (2101, 21, 'product_aux_unit', '箱', '箱', 10, 1),
    (2102, 21, 'product_aux_unit', '包', '包', 20, 1),
    (2103, 21, 'product_aux_unit', '件', '件', 30, 1),
    (2104, 21, 'product_aux_unit', '托盘', '托盘', 40, 1),

    (2201, 22, 'sale_uom', 'PIECE', '按件销售', 10, 1),
    (2202, 22, 'sale_uom', 'BOX', '按箱销售', 20, 1);

ALTER TABLE `supply_supplier_offer`
    ADD COLUMN `supply_cycle_days` INT NOT NULL DEFAULT 7 COMMENT '供货周期（天）' AFTER `min_order_qty`,
    ADD COLUMN `remark` VARCHAR(255) NULL COMMENT '可供商品备注' AFTER `valid_to`;
