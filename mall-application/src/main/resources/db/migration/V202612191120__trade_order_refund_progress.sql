-- 原订单的履约状态、支付及成交金额保持不变。历史订单只在新发生退款业务时按财务事实汇总。
ALTER TABLE trade_order
    ADD COLUMN refund_status VARCHAR(24) NULL COMMENT '原路退款进度 PENDING 在退、FAILED 失败、PARTIAL 部分已退、REFUNDED 全额已退；空表示尚未记录',
    ADD COLUMN refunding_amount DECIMAL(18,2) NULL COMMENT '原路退款在途金额，单位元',
    ADD COLUMN refunded_amount DECIMAL(18,2) NULL COMMENT '原路退款累计成功金额，单位元，不含账期冲减',
    ADD CONSTRAINT chk_trade_order_refund_progress CHECK (
        (refund_status IS NULL AND refunding_amount IS NULL AND refunded_amount IS NULL)
        OR (refund_status IS NOT NULL AND refunding_amount IS NOT NULL AND refunded_amount IS NOT NULL
            AND refunding_amount >= 0 AND refunded_amount >= 0
            AND refunding_amount + refunded_amount <= payable_amount
            AND ((CAST(refund_status AS BINARY) = 'PENDING' AND refunding_amount > 0)
                OR (CAST(refund_status AS BINARY) = 'FAILED' AND refunding_amount = 0 AND refunded_amount < payable_amount)
                OR (CAST(refund_status AS BINARY) = 'PARTIAL' AND refunding_amount = 0
                    AND refunded_amount > 0 AND refunded_amount < payable_amount)
                OR (CAST(refund_status AS BINARY) = 'REFUNDED' AND refunding_amount = 0
                    AND refunded_amount > 0 AND (pay_mode = 'CREDIT' OR refunded_amount = payable_amount))))
    );

-- 一个原路退款单号只关联一笔资金。每次明确失败后的重试单独保留，原轮次的结果不能推进新轮次。
CREATE TABLE finance_order_refund_attempt (
    id BIGINT UNSIGNED NOT NULL COMMENT '原路退款尝试主键',
    refund_no VARCHAR(32) NOT NULL COMMENT '原退款单号，重试不变',
    attempt_no INT NOT NULL COMMENT '退款尝试轮次，从 1 递增',
    status VARCHAR(24) NOT NULL COMMENT '渠道状态 PENDING 待处理、PROCESSING 处理中、FAILED 明确失败、SUCCEEDED 成功',
    failure_code VARCHAR(64) NULL COMMENT '已确认未出款的渠道失败代码',
    notified_at DATETIME(6) NULL COMMENT '本轮最近一次已核验的渠道状态时间，UTC',
    version BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '并发版本',
    created_by BIGINT UNSIGNED NULL COMMENT '创建人，系统任务为空',
    updated_by BIGINT UNSIGNED NULL COMMENT '更新人，系统任务为空',
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '本轮开始时间，UTC',
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间，UTC',
    deleted TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除标识',
    PRIMARY KEY (id),
    UNIQUE KEY uk_order_refund_attempt (refund_no, attempt_no),
    CONSTRAINT chk_order_refund_attempt_no CHECK (id > 0 AND attempt_no > 0
        AND REGEXP_LIKE(CONCAT(refund_no,'!'),'^TK[1-9][0-9]{0,18}!$','c')
        AND (CHAR_LENGTH(refund_no) < 21 OR CAST(SUBSTRING(refund_no,3) AS BINARY) <= CAST('9223372036854775807' AS BINARY))),
    CONSTRAINT chk_order_refund_attempt_status CHECK (
        (CAST(status AS BINARY) = 'PENDING' AND notified_at IS NULL AND failure_code IS NULL)
        OR (notified_at IS NOT NULL AND notified_at >= created_at AND (
            (CAST(status AS BINARY) IN ('PROCESSING','SUCCEEDED') AND failure_code IS NULL)
            OR (CAST(status AS BINARY) = 'FAILED' AND failure_code IS NOT NULL AND CHAR_LENGTH(TRIM(failure_code)) > 0)))
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='销售订单原路退款尝试记录';
