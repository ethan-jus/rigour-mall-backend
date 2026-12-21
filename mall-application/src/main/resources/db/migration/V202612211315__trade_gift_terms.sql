ALTER TABLE trade_order_gift
    ADD COLUMN promotion_snapshot JSON NULL COMMENT '成交赠品活动规则、版本、门槛及计量快照，存量缺失不回填';
