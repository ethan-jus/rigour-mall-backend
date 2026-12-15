-- 第二阶段。仅在应用已切换到独立提交记录后执行，旧下单服务不得继续写入。
-- 遇到未迁移、内容不一致或已使用的旧收退款请求键时停止，须先核对历史凭据。
CREATE TEMPORARY TABLE trade_request_retirement_guard (
    verified TINYINT NOT NULL COMMENT '旧请求凭据均已无损迁移时为1',
    CONSTRAINT ck_request_history_migrated CHECK (verified = 1)
);

INSERT INTO trade_request_retirement_guard (verified)
SELECT NOT EXISTS (
    SELECT 1 FROM trade_order o
    LEFT JOIN trade_order_submission r ON r.order_no = o.order_no
    WHERE (o.idempotency_key IS NOT NULL OR o.create_request_hash IS NOT NULL
           OR o.checkout_token_hash IS NOT NULL OR o.create_pay_expire_at IS NOT NULL)
      AND (r.id IS NULL OR r.deleted <> 0 OR NOT (CAST(r.request_key AS BINARY) <=> CAST(o.idempotency_key AS BINARY))
           OR NOT (r.request_hash <=> o.create_request_hash) OR NOT (r.quote_hash <=> o.checkout_token_hash)
           OR NOT (r.original_deadline <=> o.create_pay_expire_at))
) AND NOT EXISTS (SELECT 1 FROM finance_payment_txn WHERE idempotency_key IS NOT NULL)
  AND NOT EXISTS (SELECT 1 FROM finance_refund_txn WHERE idempotency_key IS NOT NULL);

DROP TEMPORARY TABLE trade_request_retirement_guard;

ALTER TABLE trade_order
    DROP INDEX uk_trade_order_idempotency_key,
    DROP INDEX uk_trade_order_checkout_token_hash,
    DROP COLUMN idempotency_key,
    DROP COLUMN create_request_hash,
    DROP COLUMN checkout_token_hash,
    DROP COLUMN create_pay_expire_at;

-- 商户支付流水号 txn_no、退款单号 refund_no 及渠道唯一约束原样保留。
ALTER TABLE finance_payment_txn
    DROP INDEX uk_finance_payment_txn_idempotency_key,
    DROP COLUMN idempotency_key;

ALTER TABLE finance_refund_txn
    DROP INDEX uk_finance_refund_txn_idempotency_key,
    DROP COLUMN idempotency_key;
