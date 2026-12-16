-- 历史销项申请未登记税率时保留空值，不能默认按当前税率重算。
ALTER TABLE finance_invoice_request ADD COLUMN tax_rate VARCHAR(32) NULL COMMENT '开票税率，关联 tax_rate 字典' AFTER invoice_type;
ALTER TABLE finance_supplier_invoice
    ADD COLUMN issued_at DATETIME(6) NULL COMMENT '供应商票据开具时间（UTC）',
    ADD COLUMN title VARCHAR(128) NULL COMMENT '进项发票对应供应商全称快照',
    ADD COLUMN invoice_type VARCHAR(24) NULL COMMENT '票种，关联 finance_invoice_type 字典',
    ADD COLUMN tax_rate VARCHAR(32) NULL COMMENT '开票税率快照，关联 tax_rate 字典',
    MODIFY status VARCHAR(32) NOT NULL DEFAULT 'UPLOADED' COMMENT '已上传 UPLOADED、已核实 VERIFIED、已登记 ISSUED',
    DROP INDEX idx_finance_supplier_invoice_payable_no,
    ADD UNIQUE KEY uk_supplier_payable_invoice (payable_no);
-- 进销项共同按发票编号、版本留存私桶原件。旧票无附件时允许补录首版。
ALTER TABLE finance_invoice_file_version DROP INDEX idx_finance_invoice_file_version_invoice_no,
    MODIFY invoice_no VARCHAR(64) NOT NULL COMMENT '发票号码，逻辑关联 finance_invoice_document.invoice_no 或 finance_supplier_invoice.invoice_no',
    ADD UNIQUE KEY uk_invoice_file_revision (invoice_no, version_no),
    COMMENT = '进销项发票原件版本';

INSERT INTO sys_dict_type (id, dict_code, dict_name, enabled, remark) VALUES
    (161, 'finance_receivable_status', '订单账款状态', 1, '按财务有效核销金额确认'),
    (162, 'finance_payable_status', '供应商账款状态', 1, '按供应商付款登记金额确认');
INSERT INTO sys_dict_item (id, dict_type_id, dict_code, item_code, item_label, sort_order, enabled) VALUES
    (16500, 161, 'finance_receivable_status', 'OPEN', '待收款', 10, 1),
    (16501, 161, 'finance_receivable_status', 'PARTIAL_PAID', '部分收款', 20, 1),
    (16502, 161, 'finance_receivable_status', 'PAID', '已收款', 30, 1),
    (16503, 161, 'finance_receivable_status', 'CLOSED', '已关闭', 40, 1),
    (16504, 162, 'finance_payable_status', 'OPEN', '待付款', 10, 1),
    (16505, 162, 'finance_payable_status', 'PARTIAL_PAID', '部分付款', 20, 1),
    (16506, 162, 'finance_payable_status', 'PAID', '已付款', 30, 1),
    (16507, 162, 'finance_payable_status', 'CLOSED', '已关闭', 40, 1);

-- 菜单不自动取得写入或原件查看权限，按角色勾选授权。
INSERT INTO iam_permission (id, code, name, parent_id, view_key, scope_kind, sort_order) VALUES
    (2300, 'receivables.confirm', '确认收款', 1015, NULL, 'GLOBAL', 10),
    (2301, 'receivables.batchConfirm', '批量确认收款', 1015, NULL, 'GLOBAL', 20),
    (2302, 'receivables.export', '导出订单账款', 1015, NULL, 'GLOBAL', 30),
    (2303, 'payables.confirm', '确认付款', 1016, NULL, 'GLOBAL', 40),
    (2304, 'payables.supplement', '补传付款凭证', 1016, NULL, 'GLOBAL', 50),
    (2305, 'payables.export', '导出供应商账款', 1016, NULL, 'GLOBAL', 60),
    (2306, 'payables.invoice', '上传供应商进项票', 1016, NULL, 'GLOBAL', 70),
    (2307, 'invoicePending.edit', '编辑待开票资料', 1017, NULL, 'GLOBAL', 80),
    (2308, 'invoicePending.delete', '撤销待开票申请', 1017, NULL, 'GLOBAL', 90),
    (2309, 'invoicePending.issue', '登记开票并上传原件', 1017, NULL, 'GLOBAL', 100),
    (2310, 'invoicePending.export', '导出待开票列表', 1017, NULL, 'GLOBAL', 110),
    (2311, 'invoiceDone.replace', '更换发票原件', 1018, NULL, 'GLOBAL', 120),
    (2312, 'invoiceDone.export', '导出已开票列表', 1018, NULL, 'GLOBAL', 130),
    (2313, 'invoiceDone.preview', '预览与下载发票原件', 1018, NULL, 'GLOBAL', 140);
