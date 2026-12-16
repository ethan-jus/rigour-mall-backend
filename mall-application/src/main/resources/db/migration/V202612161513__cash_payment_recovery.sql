-- 现金核销补偿仅扫描启用时间后的成功微信支付，按到账时间和主键向前翻页。
ALTER TABLE finance_payment_txn
    ADD INDEX idx_payment_recovery (biz_type, channel, status, deleted, paid_at, id);
