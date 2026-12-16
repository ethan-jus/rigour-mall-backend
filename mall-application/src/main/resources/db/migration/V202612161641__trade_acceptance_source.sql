-- 配送批次号是全局唯一业务键。旧签收明细只支持实购，历史行保留原含义。
ALTER TABLE trade_delivery_acceptance_item
    ADD COLUMN item_kind VARCHAR(8) NOT NULL DEFAULT 'SALE' COMMENT '签收来源类型（SALE 实购，GIFT 赠品）' AFTER acceptance_id,
    MODIFY COLUMN order_item_id BIGINT UNSIGNED NOT NULL COMMENT '按来源类型关联实购或赠品成交行主键',
    ADD COLUMN short_qty INT NOT NULL DEFAULT 0 COMMENT '到货短少基础件数，按本批实发扣除实签与拒收计算' AFTER rejected_qty,
    ADD INDEX idx_acceptance_source (item_kind, order_item_id, acceptance_id);

ALTER TABLE trade_delivery_acceptance
    ADD COLUMN acceptance_no VARCHAR(64) NULL COMMENT '签收回执唯一业务编号，历史未采集时为空' AFTER shipment_no,
    ADD UNIQUE KEY uk_trade_acceptance_no (acceptance_no),
    MODIFY COLUMN accept_mode VARCHAR(24) NOT NULL COMMENT '签收方式（STAFF_PROOF 线下凭证，LOGISTICS 物流回执，BUYER_CONFIRM 下单人确认，历史 AUTO_TIMEOUT 超时）',
    MODIFY COLUMN proof_keys_json JSON NULL COMMENT '签收私桶凭证数组，file_key 为对象键，url 留空，授权读取时重新签名';
