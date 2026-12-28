-- 仅新建的账期微信还款填写截止时间。历史收款和现金支付不进入还款补偿。
ALTER TABLE finance_payment_txn
    ADD COLUMN repayment_expire_at DATETIME(6) NULL COMMENT '微信账期还款截止时间（UTC）',
    ADD INDEX idx_payment_repayment_expiry (status, repayment_expire_at, id);
