-- 一家俱乐部一个授信账户。保留旧实例必需的 account_id，新业务按 club_code 关联。
-- 仅复制原账户已有的业务编号。不从订单猜测归属，不更新历史账务金额、版本或审计时间。
-- 在 DDL 前拒绝孤立账户、缺失编码或与原订单俱乐部不一致的引用。
SELECT invalid_link INTO @mall_credit_link_check FROM (
    SELECT 'OK' AS invalid_link
    UNION ALL
    SELECT 'credit_account' WHERE EXISTS (
        SELECT 1 FROM (
            SELECT account_id, order_no FROM credit_reservation
            UNION ALL
            SELECT account_id, order_no FROM credit_movement
        ) s
        LEFT JOIN credit_account a ON a.id=s.account_id
        LEFT JOIN trade_order o ON o.order_no=s.order_no
        WHERE NULLIF(TRIM(a.club_code), '') IS NULL OR
            (o.club_code IS NOT NULL AND CAST(o.club_code AS BINARY) <> CAST(a.club_code AS BINARY)))
) AS checked_links;

ALTER TABLE credit_reservation
    ADD COLUMN club_code VARCHAR(64) NULL COMMENT '授信账户的俱乐部编码，关联 credit_account.club_code' AFTER account_id,
    ADD INDEX idx_credit_reservation_club_code (club_code);

ALTER TABLE credit_movement
    ADD COLUMN club_code VARCHAR(64) NULL COMMENT '额度流水所属俱乐部编码，关联 credit_account.club_code' AFTER account_id,
    ADD INDEX idx_credit_movement_club_code (club_code);

UPDATE credit_reservation r JOIN credit_account a ON a.id = r.account_id
SET r.club_code = a.club_code, r.updated_at = r.updated_at
WHERE r.club_code IS NULL AND NULLIF(TRIM(a.club_code), '') IS NOT NULL;

UPDATE credit_movement m JOIN credit_account a ON a.id = m.account_id
SET m.club_code = a.club_code, m.updated_at = m.updated_at
WHERE m.club_code IS NULL AND NULLIF(TRIM(a.club_code), '') IS NOT NULL;
