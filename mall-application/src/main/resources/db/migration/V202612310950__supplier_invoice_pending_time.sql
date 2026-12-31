-- 历史应付不回填。仅对结算来源明确要求待开的旧单，在读取时使用建账时间。
ALTER TABLE finance_supplier_payable
    ADD COLUMN invoice_pending_at DATETIME(6) NULL COMMENT '进入待开票的时间（UTC），未标记或历史时间未知为空';
