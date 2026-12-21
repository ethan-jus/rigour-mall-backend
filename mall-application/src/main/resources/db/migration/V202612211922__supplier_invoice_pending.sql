-- 缺少进项票不等于已明确待开。存量应付不倒填，已登记的有效进项票仍以票据事实为准。
ALTER TABLE finance_supplier_payable
    ADD COLUMN invoice_pending TINYINT(1) NOT NULL DEFAULT 0 COMMENT '供应商进项票待开标记，0未标记，1明确待开，有效进项票优先',
    ADD CONSTRAINT chk_supplier_payable_invoice_pending CHECK (invoice_pending IN (0, 1)),
    ADD KEY idx_payable_invoice_pending (invoice_pending, deleted, id);
