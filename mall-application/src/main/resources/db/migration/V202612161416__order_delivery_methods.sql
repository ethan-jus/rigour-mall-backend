-- 仓配回执使用 SELF_DELIVERY、INSTALL。保留历史 SELF 供旧单回显，不改历史单据或已有字典配置。
INSERT INTO sys_dict_item (id, dict_type_id, dict_code, item_code, item_label, sort_order, enabled)
SELECT m.id, t.id, t.dict_code, m.item_code, m.item_label, m.sort_order, 1
FROM sys_dict_type t
CROSS JOIN (
    SELECT 13303 AS id, 'SELF_DELIVERY' AS item_code, '自送' AS item_label, 30 AS sort_order
    UNION ALL SELECT 13304, 'INSTALL', '配送含安装', 40
) m
WHERE t.dict_code = 'trade_order_delivery_method' AND t.deleted = 0
  AND NOT EXISTS (
      SELECT 1 FROM sys_dict_item i
      WHERE i.dict_type_id = t.id AND i.item_code = m.item_code AND i.deleted = 0
  );
