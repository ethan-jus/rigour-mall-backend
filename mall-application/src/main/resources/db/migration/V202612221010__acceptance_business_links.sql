-- 一期扩展。签收行与应收分期保留原键，旧实例和售后仍可按 ID 读取。
-- 沿用 V202612152000 的预检方式。孤立签收引用或跨单关联使 SELECT INTO 返回多行，
-- 在业务表 DDL 前终止。没有关联签收的分期、原回执没有编号的历史行均不推测新号。
SELECT invalid_link INTO @mall_acceptance_link_check FROM (
    SELECT 'OK' AS invalid_link
    UNION ALL
    SELECT 'trade_delivery_acceptance_item' WHERE EXISTS (
        SELECT 1 FROM trade_delivery_acceptance_item i
        LEFT JOIN trade_delivery_acceptance a ON a.id = i.acceptance_id
        WHERE a.id IS NULL)
    UNION ALL
    SELECT 'finance_receivable_part' WHERE EXISTS (
        SELECT 1 FROM finance_receivable_part p
        LEFT JOIN finance_receivable r ON r.receivable_no = p.receivable_no
        LEFT JOIN trade_delivery_acceptance a ON a.id = p.acceptance_id
        WHERE p.acceptance_id IS NOT NULL
          AND (a.id IS NULL OR r.id IS NULL OR a.order_no IS NULL OR r.order_no IS NULL
               OR CAST(a.order_no AS BINARY) <> CAST(r.order_no AS BINARY)))
) AS checked_links;

ALTER TABLE trade_delivery_acceptance_item
    ADD COLUMN acceptance_no VARCHAR(64) NULL COMMENT '签收回执业务编号，历史未采集或旧版写入时可空' AFTER acceptance_id,
    ADD KEY idx_acceptance_item_no (acceptance_no, deleted);
ALTER TABLE finance_receivable_part
    ADD COLUMN acceptance_no VARCHAR(64) NULL COMMENT '同订单客户签收回执业务编号，未关联签收或无可靠编号时可空' AFTER acceptance_id,
    ADD KEY idx_receivable_part_acceptance_no (acceptance_no);

-- 只回填可验证的编号，版本、业务修改时间、金额、状态及所有历史原键均保持不变。
UPDATE trade_delivery_acceptance_item i
JOIN trade_delivery_acceptance a ON a.id = i.acceptance_id
SET i.acceptance_no = a.acceptance_no, i.updated_at = i.updated_at
WHERE i.acceptance_no IS NULL AND TRIM(a.acceptance_no) <> '';

UPDATE finance_receivable_part p
JOIN finance_receivable r ON r.receivable_no = p.receivable_no
JOIN trade_delivery_acceptance a ON a.id = p.acceptance_id
    AND CAST(a.order_no AS BINARY) = CAST(r.order_no AS BINARY)
SET p.acceptance_no = a.acceptance_no, p.updated_at = p.updated_at
WHERE p.acceptance_no IS NULL AND TRIM(a.acceptance_no) <> '';
