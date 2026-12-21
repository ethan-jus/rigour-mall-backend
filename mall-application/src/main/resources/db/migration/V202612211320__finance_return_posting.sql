-- 财务过账待办与最后一条核收同事务落库。仅扫描新增待办，不把历史差异当成可自动重试记录。
CREATE TABLE finance_return_posting (
    id BIGINT UNSIGNED NOT NULL COMMENT '清算待办雪花主键',
    order_no VARCHAR(32) NOT NULL COMMENT '销售订单号',
    aftersale_no VARCHAR(32) NOT NULL COMMENT '退货退款售后单号',
    status VARCHAR(12) NOT NULL DEFAULT 'WAITING' COMMENT 'WAITING 待重查，POSTED 已入账，REVIEW 待人工核实',
    retries INT UNSIGNED NOT NULL DEFAULT 0 COMMENT '后台复核次数，最多五次',
    next_at DATETIME(6) NOT NULL COMMENT '最早复核时间，UTC',
    version BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '并发版本',
    created_by BIGINT UNSIGNED NULL COMMENT '创建人，系统任务为空',
    updated_by BIGINT UNSIGNED NULL COMMENT '更新人，系统任务为空',
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间，UTC',
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间，UTC',
    deleted TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除标识',
    PRIMARY KEY (id),
    UNIQUE KEY uk_finance_posting_after (aftersale_no),
    KEY idx_finance_posting_due (status,deleted,next_at,id),
    CONSTRAINT chk_posting_state CHECK (id > 0 AND retries <= 5 AND status IN ('WAITING','POSTED','REVIEW')),
    CONSTRAINT chk_finance_posting_origin CHECK (REGEXP_LIKE(CONCAT(order_no, '!'),'^DD[1-9][0-9]{0,18}!$','c')
        AND (CHAR_LENGTH(order_no) < 21 OR CAST(SUBSTRING(order_no,3) AS BINARY) <= CAST('9223372036854775807' AS BINARY))
        AND REGEXP_LIKE(CONCAT(aftersale_no, '!'),'^SH[1-9][0-9]{0,18}!$','c')
        AND (CHAR_LENGTH(aftersale_no) < 21 OR CAST(SUBSTRING(aftersale_no,3) AS BINARY) <= CAST('9223372036854775807' AS BINARY)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='退货核收后财务复核待办';
