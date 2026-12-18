-- 既有参考值保持停用，管理员明确开启后才参与后续现金报价。
ALTER TABLE credit_risk_policy
    ADD COLUMN cash_discount_enabled TINYINT(1) NOT NULL DEFAULT 0 COMMENT '基础现金折扣参与自动择优',
    MODIFY COLUMN cash_discount DECIMAL(4,2) NULL COMMENT '基础现金折数，10 表示原价',
    ADD CONSTRAINT ck_credit_cash_switch CHECK (cash_discount_enabled IN (0, 1)),
    ADD CONSTRAINT ck_credit_checkout_policy CHECK (
        policy_version <> 'ORDER-WARNING' OR (
            default_club_limit >= 0 AND warn_before_days BETWEEN 0 AND 30
            AND ((cash_discount IS NULL AND cash_discount_enabled = 0)
                 OR (cash_discount IS NOT NULL AND cash_discount > 0 AND cash_discount <= 10))
        )
    );

-- 退货使用独立业务类型，保护取消、历史冲销等其他 RELEASE。唯一键 uk_credit_move_idem 防止同一售后重复退额。
ALTER TABLE credit_movement
    MODIFY COLUMN biz_type VARCHAR(32) NOT NULL COMMENT '业务类型(RESERVE/RELEASE/REPAY/LIMIT_ADJUST/RETURN_RELEASE退货释放)',
    ADD CONSTRAINT ck_credit_return_release CHECK (
    biz_type <> 'RETURN_RELEASE' OR (
        CAST(biz_type AS BINARY) = CAST('RETURN_RELEASE' AS BINARY)
        AND order_no IS NOT NULL AND REGEXP_LIKE(CONCAT(order_no,'!'), '^DD[1-9][0-9]{0,18}!$', 'c')
        AND (CHAR_LENGTH(order_no)<21 OR CAST(SUBSTRING(order_no,3) AS BINARY)<=CAST('9223372036854775807' AS BINARY))
        AND REGEXP_LIKE(CONCAT(biz_no,'!'), '^SH[1-9][0-9]{0,18}!$', 'c')
        AND (CHAR_LENGTH(biz_no)<21 OR CAST(SUBSTRING(biz_no,3) AS BINARY)<=CAST('9223372036854775807' AS BINARY))
        AND delta_amount<0 AND after_used_amount>=0
    )
);
