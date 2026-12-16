-- 小程序成交幂等与业务快照。历史订单继续使用原数据，新增字段在历史单上保持空值。
ALTER TABLE trade_order
    ADD COLUMN create_request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT '规范化建单请求SHA-256摘要',
    ADD COLUMN checkout_token_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT '成功消费的预结算令牌SHA-256摘要',
    ADD COLUMN buyer_phone_snapshot VARCHAR(24) NULL COMMENT '下单时已核验的买家手机号快照',
    ADD COLUMN freight_amount DECIMAL(18,2) NULL COMMENT '成交运费金额（人民币元）',
    ADD COLUMN credit_term_code VARCHAR(64) NULL COMMENT '建单时冻结的账期档位编码，现金单为空',
    ADD COLUMN credit_term_days INT NULL COMMENT '建单时冻结的账期天数，现金单为空',
    ADD COLUMN create_pay_expire_at DATETIME(6) NULL COMMENT '建单时的原始现金付款截止时间（UTC），供幂等重放',
    ADD UNIQUE KEY uk_trade_order_checkout_token_hash (checkout_token_hash);

ALTER TABLE trade_order_item
    ADD COLUMN sale_product_no VARCHAR(40) NULL COMMENT '成交时的在售商品业务编号',
    ADD COLUMN product_code VARCHAR(64) NULL COMMENT '成交时的商品业务编码',
    ADD COLUMN sku_code VARCHAR(64) NULL COMMENT '成交时的SKU业务编码',
    ADD COLUMN sale_unit VARCHAR(24) NULL COMMENT '成交的售卖单位（SINGLE单个或CASE整箱）',
    ADD COLUMN sale_quantity INT NULL COMMENT '成交的售卖单位数，实购基础件数仍用ordered_qty',
    ADD COLUMN sale_unit_price DECIMAL(18,2) NULL COMMENT '成交的每售卖单位单价（人民币元）',
    ADD COLUMN line_discount_amount DECIMAL(18,2) NULL COMMENT '成交行分摊的优惠（人民币元）',
    ADD COLUMN catalog_version VARCHAR(128) NULL COMMENT '下单复核时读取的在售目录版本',
    ADD COLUMN cover_file_key_snapshot VARCHAR(512) NULL COMMENT '成交时的商品封面对象键快照';

ALTER TABLE trade_order_gift
    ADD COLUMN rule_no VARCHAR(64) NULL COMMENT '成交时的买赠规则业务编号',
    ADD COLUMN sku_code VARCHAR(64) NULL COMMENT '成交时的赠品SKU业务编码';


ALTER TABLE trade_club_order_verification
    ADD COLUMN buyer_id BIGINT UNSIGNED NULL COMMENT '本次负责人核验授权的下单用户，逻辑引用identity_user.id',
    ADD COLUMN checkout_token_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT '授权绑定的预结算令牌SHA-256摘要',
    ADD COLUMN approval_token_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT '单次使用的负责人审批令牌SHA-256摘要',
    ADD UNIQUE KEY uk_trade_club_verification_approval_token_hash (approval_token_hash);
