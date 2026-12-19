-- 定期规则只授予销售手动改价范围。历史倍率留档，交易和改价均不再读取它。
-- 与原编号迁移一致，仅兼容原行已有的历史值，不回写原规则与订单。
SET @saved_concat_limit = @@SESSION.group_concat_max_len;
SET SESSION group_concat_max_len = 16777216;
SELECT GROUP_CONCAT(CASE WHEN discount_rate <> 1 THEN CONCAT('WHEN ', id, ' THEN ', discount_rate) END ORDER BY id SEPARATOR ' '),
       GROUP_CONCAT(CASE WHEN sales_min_rate_bps IS NULL AND sales_max_rate_bps IS NULL THEN id END ORDER BY id),
       GROUP_CONCAT(CASE WHEN sales_min_rate_bps IS NOT NULL AND min_order_amount = 0 THEN id END ORDER BY id),
       GROUP_CONCAT(CASE WHEN sales_min_rate_bps IS NOT NULL AND valid_to IS NULL THEN id END ORDER BY id)
INTO @original_rates, @unassigned, @no_threshold, @open_ended
FROM catalog_cash_discount_rule;

SET @sales_rules_ddl = CONCAT(
    'ALTER TABLE catalog_cash_discount_rule ',
    'MODIFY discount_rate DECIMAL(10,4) NOT NULL DEFAULT 1.0000 COMMENT ''历史自动倍率留档，新建固定为原价，不参与计价'', ',
    'MODIFY sales_min_rate_bps INT NULL COMMENT ''授权销售手动折扣下限基点，历史未授权可空'', ',
    'MODIFY sales_max_rate_bps INT NULL COMMENT ''授权销售手动折扣上限基点，历史未授权可空'', ',
    'ALTER COLUMN enabled SET DEFAULT 0, ',
    'ADD CONSTRAINT chk_cash_rule_archived_rate CHECK (discount_rate = ',
    IF(@original_rates IS NULL, '1', CONCAT('(CASE id ', @original_rates, ' ELSE 1 END)')), '), ',
    'ADD CONSTRAINT chk_cash_rule_sales_range CHECK (',
    IF(@unassigned IS NULL, '', CONCAT('(id IN (', @unassigned, ') AND sales_min_rate_bps IS NULL AND sales_max_rate_bps IS NULL) OR ')),
    '(sales_min_rate_bps IS NOT NULL AND sales_max_rate_bps IS NOT NULL ',
    'AND sales_min_rate_bps BETWEEN 1000 AND 10000 AND sales_max_rate_bps BETWEEN sales_min_rate_bps AND 10000 ',
    'AND MOD(sales_min_rate_bps, 100)=0 AND MOD(sales_max_rate_bps, 100)=0 ',
    'AND (min_order_amount > 0',
    IF(@no_threshold IS NULL, '', CONCAT(' OR (min_order_amount = 0 AND id IN (', @no_threshold, '))')), ') ',
    'AND ((valid_to IS NOT NULL AND valid_to > valid_from)',
    IF(@open_ended IS NULL, '', CONCAT(' OR (valid_to IS NULL AND id IN (', @open_ended, '))')), ')))');
SET SESSION group_concat_max_len = @saved_concat_limit;
PREPARE sales_rules FROM @sales_rules_ddl;
EXECUTE sales_rules;
DEALLOCATE PREPARE sales_rules;
