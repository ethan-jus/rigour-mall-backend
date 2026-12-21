-- 只接受上游携带实际验收凭据的应付确认事件。没有凭据的历史账款不从今日档案倒填。
ALTER TABLE finance_supplier_payable
    ADD COLUMN settlement_mode_snapshot VARCHAR(64) NULL COMMENT '形成应付时供应商结算方式编码，关联 settlement_mode 字典',
    ADD COLUMN tax_rate_snapshot VARCHAR(32) NULL COMMENT '形成应付时供应商税率编码，关联 tax_rate 字典，未填写可空',
    ADD COLUMN invoice_type_snapshot VARCHAR(64) NULL COMMENT '形成应付时供应商开票类型编码，关联 invoice_type 字典，未填写可空',
    ADD COLUMN terms_recorded_at DATETIME(6) NULL COMMENT '应付结算条件首次确认入账时间（UTC），无可靠快照时为空';
