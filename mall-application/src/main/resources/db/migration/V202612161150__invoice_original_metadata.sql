-- 财务线下开票。内部关联号不作为票面号码，票面信息以每次上传的原件为准。
ALTER TABLE finance_invoice_document
    MODIFY invoice_no VARCHAR(64) NOT NULL COMMENT '发票内部唯一编号，关联订单分摊和原件版本',
    MODIFY red_for_invoice_no VARCHAR(64) NULL COMMENT '被红冲的蓝字发票内部编号，关联 finance_invoice_document.invoice_no',
    MODIFY issued_at DATETIME(6) NULL COMMENT '财务登记的当前票面开具日期（北京时间零点转 UTC），未登记为空';
ALTER TABLE finance_invoice_document_order
    MODIFY invoice_no VARCHAR(64) NOT NULL COMMENT '发票内部编号，关联 finance_invoice_document.invoice_no';
ALTER TABLE finance_supplier_invoice
    MODIFY invoice_no VARCHAR(64) NOT NULL COMMENT '进项票内部唯一编号，关联原件版本';
ALTER TABLE finance_invoice_file_version
    MODIFY invoice_no VARCHAR(64) NOT NULL COMMENT '发票内部编号，关联 finance_invoice_document.invoice_no 或 finance_supplier_invoice.invoice_no',
    ADD COLUMN printed_no VARCHAR(100) NULL COMMENT '该版原件的票面号码，按线下票据登记，可留空',
    ADD COLUMN issued_at DATETIME(6) NULL COMMENT '该版票面开具日期（北京时间零点转 UTC），未登记为空';

-- 原有单据号保持不变。旧系统的 FP 流水不能作为真实票面号。历史无原件时不构造版本。
UPDATE finance_invoice_file_version v
LEFT JOIN finance_invoice_document d ON d.invoice_no = v.invoice_no
LEFT JOIN finance_supplier_invoice s ON s.invoice_no = v.invoice_no
SET v.printed_no = IF(v.invoice_no REGEXP '^FP[0-9]{18,19}$', NULL, v.invoice_no),
    v.issued_at = COALESCE(d.issued_at, s.issued_at),
    v.updated_at = v.updated_at
WHERE d.id IS NOT NULL OR s.id IS NOT NULL;

-- 同一票据仅有一个当前版本，进销项的有效票面号码共用唯一约束，历史和未填写的号码不占用。
CREATE UNIQUE INDEX uk_invoice_current_printed_no ON finance_invoice_file_version
    ((CASE WHEN is_current = 1 AND deleted = 0 THEN printed_no ELSE NULL END));
CREATE UNIQUE INDEX uk_invoice_current_original ON finance_invoice_file_version
    ((CASE WHEN is_current = 1 AND deleted = 0 THEN invoice_no ELSE NULL END));
