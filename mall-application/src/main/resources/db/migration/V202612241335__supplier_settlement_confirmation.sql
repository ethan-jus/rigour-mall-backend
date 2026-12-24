-- 仅占用新确认的来源编号，不回填历史应付。结算金额和条件与应付同时落库，原单不得重复建账。
CREATE TABLE finance_supplier_settlement (
    id BIGINT UNSIGNED NOT NULL COMMENT '结算确认记录主键',
    settlement_no VARCHAR(64) NOT NULL COMMENT '上游结算确认单号',
    purchase_receipt_no VARCHAR(32) NOT NULL COMMENT '采购验收单号',
    payable_no VARCHAR(32) NOT NULL COMMENT '本次生成的财务应付单号',
    qualified_qty BIGINT UNSIGNED NOT NULL COMMENT '确认时原验收单合格总件数',
    invoice_requested TINYINT NOT NULL COMMENT '结算确认时是否明确待开进项票',
    version BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '并发版本',
    created_by BIGINT UNSIGNED NOT NULL COMMENT '确认员工',
    updated_by BIGINT UNSIGNED NOT NULL COMMENT '更新员工',
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间（UTC）',
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC）',
    deleted TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除标记',
    PRIMARY KEY (id),
    UNIQUE KEY uk_supplier_settlement_no (settlement_no),
    UNIQUE KEY uk_supplier_settlement_receipt (purchase_receipt_no),
    UNIQUE KEY uk_supplier_settlement_payable (payable_no),
    CONSTRAINT chk_supplier_settlement CHECK (qualified_qty > 0 AND invoice_requested IN (0, 1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='供应商应付结算确认来源';
