-- 03 俱乐部等级，1207 原型 assets/mock.js 与 assets/dialogs.js。
-- 仅修正完整、未编辑的初始化规则，保留运营保存的全部版本和任何手动调整。
SET @club_original_defaults = (
    SELECT COUNT(*) = 3 AND SUM(CASE WHEN
           rule_version = 'v1' AND status = 'ACTIVE' AND deleted = 0 AND version = 1
           AND created_by IS NULL AND updated_by IS NULL AND created_at = updated_at
           AND effective_at = '2026-01-01 00:00:00.000000'
           AND ((id = 1 AND level_code = 'C' AND level_name = 'C 级俱乐部' AND min_completed_amount = 10000 AND discount_rate = 0.9500)
             OR (id = 2 AND level_code = 'B' AND level_name = 'B 级俱乐部' AND min_completed_amount = 50000 AND discount_rate = 0.9000)
             OR (id = 3 AND level_code = 'A' AND level_name = 'A 级俱乐部' AND min_completed_amount = 150000 AND discount_rate = 0.8500))
           THEN 1 ELSE 0 END) = 3
    FROM customer_club_level_rule
);

UPDATE customer_club_level_rule
SET min_completed_amount = CASE level_code WHEN 'C' THEN 1000 WHEN 'B' THEN 5000 WHEN 'A' THEN 10000 END,
    discount_rate = CASE level_code WHEN 'C' THEN 0.9500 WHEN 'B' THEN 0.8000 WHEN 'A' THEN 0.7000 END,
    version = version + 1
WHERE @club_original_defaults = 1 AND id IN (1, 2, 3) AND rule_version = 'v1'
  AND status = 'ACTIVE' AND deleted = 0 AND version = 1 AND updated_by IS NULL;
