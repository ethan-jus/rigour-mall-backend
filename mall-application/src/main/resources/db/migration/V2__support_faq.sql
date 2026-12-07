CREATE TABLE support_faq (
    id         CHAR(36)     NOT NULL PRIMARY KEY,
    question   VARCHAR(200) NOT NULL,
    answer     TEXT         NOT NULL,
    category   VARCHAR(40)  NOT NULL,
    enabled    BOOLEAN      NOT NULL,
    version    BIGINT       NOT NULL,
    created_at DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    INDEX ix_support_faq_published (enabled, created_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
