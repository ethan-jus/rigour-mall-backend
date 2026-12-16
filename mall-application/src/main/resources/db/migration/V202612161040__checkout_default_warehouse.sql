-- 下单时按商品、赠品分别冻结默认发货仓。历史订单不根据当前仓库或品类倒推。
ALTER TABLE trade_order_item
    ADD COLUMN default_warehouse_code VARCHAR(64) NULL COMMENT '下单时默认发货仓编码，关联 supply_warehouse.warehouse_code，历史未分仓为空' AFTER sku_code;
ALTER TABLE trade_order_gift
    ADD COLUMN default_warehouse_code VARCHAR(64) NULL COMMENT '下单时赠品默认发货仓编码，关联 supply_warehouse.warehouse_code，历史未分仓为空' AFTER sku_code;
