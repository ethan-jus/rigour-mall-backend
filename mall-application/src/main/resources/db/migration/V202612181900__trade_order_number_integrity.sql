-- 订单号使用大写 DD 和本单正数主键的十进制表示，位数随主键增长。
-- 按字节比较，防止不区分大小写的排序规则接受错误前缀。历史异常由发布前核对，迁移不改号、不删单。
ALTER TABLE trade_order
    ADD CONSTRAINT chk_trade_order_number
    CHECK (id > 0 AND CAST(order_no AS BINARY) = CAST(CONCAT('DD', id) AS BINARY));
