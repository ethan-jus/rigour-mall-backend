-- 仅在两个索引都是可见、升序、全列 BTREE，且三列次序一致时去掉普通索引。
-- 任一索引已与预期不同，标量子查询返回两行并在第一条 DDL 前停止。
SET @cart_index_verified = (
    SELECT 1
    UNION ALL
    SELECT 0 WHERE 2 <> (
        SELECT COUNT(*) FROM (
            SELECT index_name
            FROM information_schema.statistics
            WHERE table_schema = DATABASE() AND table_name = 'trade_cart_item'
              AND ((index_name = 'uk_cart_user_club_sku' AND non_unique = 0)
                   OR (index_name = 'idx_trade_cart_item_user_no' AND non_unique = 1))
            GROUP BY index_name
            HAVING COUNT(*) = 3
               AND GROUP_CONCAT(column_name ORDER BY seq_in_index) = 'user_no,club_code,sku_code'
               AND SUM(index_type = 'BTREE' AND is_visible = 'YES' AND collation = 'A' AND sub_part IS NULL) = 3
        ) AS matched_indexes
    )
);

-- 每版记录同一订单的折前金额。调价前应付取上一版 adjusted_amount，不回写历史金额。
ALTER TABLE trade_order_price_version
    MODIFY COLUMN original_amount DECIMAL(18,2) NOT NULL COMMENT '商品折前总额（不含运费）';

ALTER TABLE trade_cart_item DROP INDEX idx_trade_cart_item_user_no;
