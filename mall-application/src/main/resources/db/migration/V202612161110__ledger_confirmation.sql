-- 一笔真实流水只能在对应收付台账登记一次，流水冲突须核实原始单据，不自动覆盖历史。
ALTER TABLE finance_receipt
    ADD UNIQUE KEY uk_finance_receipt_serial (bank_serial_no);
ALTER TABLE finance_supplier_payment
    ADD UNIQUE KEY uk_finance_supplier_payment_serial (bank_serial_no);
-- 补传只追加凭证，不生成零元付款记录。使用一批附件共同的业务时间区分补传历史。
ALTER TABLE finance_supplier_payment_voucher
    ADD COLUMN supplemented_at DATETIME(6) NULL COMMENT '结清后补传时间（UTC），随付款上传时为空';
