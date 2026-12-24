-- 红字发票原件使用原有私有文件版本表。内部回执无附件时不伪造历史文件。
ALTER TABLE finance_invoice_reversal_receipt
    ADD COLUMN reason VARCHAR(300) NULL COMMENT '财务登记的线下红冲原因',
    ADD COLUMN original_digest CHAR(64) NULL COMMENT '红票原件内容摘要';

INSERT INTO iam_permission (id, code, name, parent_id, view_key, scope_kind, sort_order) VALUES
    (2314, 'invoiceDone.reverse', '登记商户发票红冲', 1018, NULL, 'GLOBAL', 150),
    (2315, 'invoiceDone.reopen', '重开商户发票', 1018, NULL, 'GLOBAL', 160);
