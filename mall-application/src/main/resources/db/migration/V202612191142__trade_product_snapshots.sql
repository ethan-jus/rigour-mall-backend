-- 冻结新订单的成交资料。历史订单没有可靠的原始快照，不按当前主档回填。
ALTER TABLE trade_order_item
    ADD COLUMN base_unit_snapshot VARCHAR(64) NULL COMMENT '成交基础计量单位',
    ADD COLUMN category_name_snapshot VARCHAR(160) NULL COMMENT '成交品类名称',
    ADD COLUMN supplier_name_snapshot VARCHAR(255) NULL COMMENT '成交供应商名称，无供应商信息时为空';

ALTER TABLE trade_order_gift
    ADD COLUMN product_code VARCHAR(64) NULL COMMENT '成交赠品商品编码',
    ADD COLUMN sku_spec_snapshot VARCHAR(255) NULL COMMENT '成交赠品规格摘要',
    ADD COLUMN base_unit_snapshot VARCHAR(64) NULL COMMENT '成交赠品基础计量单位',
    ADD COLUMN category_name_snapshot VARCHAR(160) NULL COMMENT '成交赠品品类名称',
    ADD COLUMN supplier_name_snapshot VARCHAR(255) NULL COMMENT '成交赠品供应商名称，无供应商信息时为空',
    ADD COLUMN sale_unit VARCHAR(24) NULL COMMENT '赠送计量模式，SINGLE 单个或 CASE 整箱',
    ADD COLUMN sale_quantity INT NULL COMMENT '按赠送单位计量的数量',
    ADD COLUMN pieces_per_box INT NULL COMMENT '成交每赠送单位基础件数，单个为 1',
    ADD CONSTRAINT ck_trade_order_gift_pack CHECK (
        (sale_unit IS NULL AND sale_quantity IS NULL AND pieces_per_box IS NULL)
        OR (sale_unit IS NOT NULL AND sale_quantity IS NOT NULL AND pieces_per_box IS NOT NULL
            AND sale_quantity > 0 AND pieces_per_box > 0
            AND ((BINARY sale_unit = 'SINGLE' AND pieces_per_box = 1) OR BINARY sale_unit = 'CASE')
            AND sale_quantity * pieces_per_box = planned_qty)
    );
