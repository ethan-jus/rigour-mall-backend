-- 同一业务归属内共用包裹。不同客户、不同用途不能凭猜中的单号读到已有轨迹。
CREATE TABLE supply_logistics_waybill (
    id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
    owner_key VARCHAR(128) NOT NULL COMMENT '去重范围，订单、售后、调拨或采购批次',
    carrier_code VARCHAR(64) NOT NULL,
    tracking_no VARCHAR(64) NOT NULL,
    phone_tail VARCHAR(4) NULL COMMENT '仅需校验电话的承运商',
    subscription VARCHAR(24) NOT NULL,
    attempts INT NOT NULL DEFAULT 0,
    next_at DATETIME(6) NULL COMMENT '下次订阅或补查时间 UTC',
    refreshed_at DATETIME(6) NULL,
    synced_at DATETIME(6) NULL,
    latest_state VARCHAR(32) NULL,
    latest_at DATETIME(6) NULL,
    signed_at DATETIME(6) NULL COMMENT '承运商送达时间，不代表客户验收',
    nodes_json JSON NULL,
    last_error VARCHAR(128) NULL,
    version BIGINT UNSIGNED NOT NULL DEFAULT 1,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    created_by BIGINT UNSIGNED NULL,
    updated_by BIGINT UNSIGNED NULL,
    deleted TINYINT(1) NOT NULL DEFAULT 0,
    UNIQUE KEY uk_logistics_parcel (owner_key, carrier_code, tracking_no),
    KEY idx_logistics_due (next_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='快递100运单与轨迹缓存';

CREATE TABLE supply_logistics_relation (
    id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
    waybill_id BIGINT UNSIGNED NOT NULL,
    biz_type VARCHAR(32) NOT NULL,
    biz_no VARCHAR(96) NOT NULL,
    item_id BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '换货补发明细，其他类型为零',
    version BIGINT UNSIGNED NOT NULL DEFAULT 1,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    created_by BIGINT UNSIGNED NULL,
    updated_by BIGINT UNSIGNED NULL,
    deleted TINYINT(1) NOT NULL DEFAULT 0,
    UNIQUE KEY uk_logistics_business (biz_type, biz_no, item_id),
    KEY idx_logistics_waybill (waybill_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='业务单据与物流运单关联';
