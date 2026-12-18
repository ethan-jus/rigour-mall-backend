-- 按各单据自己的编号来源校验。应用分配的独立流水不要求和该表主键相等。
-- 升级前的自定义活动、内置及历史档位、旧应收仅按原主键与编号组合保留。
-- 仅拼接服务端计算的十六进制摘要，不引入原始业务数据，不用创建时间豁免新单。
SET @saved_concat_limit = @@SESSION.group_concat_max_len;
SET SESSION group_concat_max_len = 16777216;

SELECT GROUP_CONCAT(QUOTE(SHA2(CONCAT(id, ':', HEX(rule_code)), 256)) ORDER BY id)
INTO @previous_codes FROM catalog_cash_discount_rule
WHERE NOT (id > 0 AND CAST(rule_code AS BINARY) = CAST(CONCAT('CD', id) AS BINARY));
SET @number_check = CONCAT(
    'ALTER TABLE catalog_cash_discount_rule ADD CONSTRAINT chk_cash_discount_number CHECK (',
    '(id > 0 AND CAST(rule_code AS BINARY) = CAST(CONCAT(''CD'', id) AS BINARY))',
    IF(@previous_codes IS NULL, '', CONCAT(
        ' OR SHA2(CONCAT(id, '':'', HEX(rule_code)), 256) IN (', @previous_codes, ')')), ')');
PREPARE check_stmt FROM @number_check;
EXECUTE check_stmt;
DEALLOCATE PREPARE check_stmt;

SELECT GROUP_CONCAT(QUOTE(SHA2(CONCAT(id, ':', HEX(term_code), ':', IFNULL(HEX(contract_template_code), '-')), 256)) ORDER BY id)
INTO @previous_codes FROM credit_payment_term_option
WHERE NOT (id > 0 AND CAST(term_code AS BINARY) = CAST(CONCAT('TERM', id) AS BINARY)
    AND contract_template_code IS NOT NULL
    AND CAST(contract_template_code AS BINARY) = CAST(CONCAT('CT-TERM-', id) AS BINARY));
SET @number_check = CONCAT(
    'ALTER TABLE credit_payment_term_option ADD CONSTRAINT chk_credit_term_number CHECK (',
    '(id > 0 AND CAST(term_code AS BINARY) = CAST(CONCAT(''TERM'', id) AS BINARY) ',
    'AND contract_template_code IS NOT NULL ',
    'AND CAST(contract_template_code AS BINARY) = CAST(CONCAT(''CT-TERM-'', id) AS BINARY))',
    IF(@previous_codes IS NULL, '', CONCAT(
        ' OR SHA2(CONCAT(id, '':'', HEX(term_code), '':'', IFNULL(HEX(contract_template_code), ''-'')), 256) IN (',
        @previous_codes, ')')), ')');
PREPARE check_stmt FROM @number_check;
EXECUTE check_stmt;
DEALLOCATE PREPARE check_stmt;

SELECT GROUP_CONCAT(QUOTE(SHA2(CONCAT(id, ':', HEX(receivable_no)), 256)) ORDER BY id)
INTO @previous_codes FROM finance_receivable
WHERE NOT (id > 0 AND CAST(receivable_no AS BINARY) = CAST(CONCAT('AR', id) AS BINARY));
SET @number_check = CONCAT(
    'ALTER TABLE finance_receivable ADD CONSTRAINT chk_receivable_number CHECK (',
    '(id > 0 AND CAST(receivable_no AS BINARY) = CAST(CONCAT(''AR'', id) AS BINARY))',
    IF(@previous_codes IS NULL, '', CONCAT(
        ' OR SHA2(CONCAT(id, '':'', HEX(receivable_no)), 256) IN (', @previous_codes, ')')), ')');
PREPARE check_stmt FROM @number_check;
EXECUTE check_stmt;
DEALLOCATE PREPARE check_stmt;

SET SESSION group_concat_max_len = @saved_concat_limit;
SET @previous_codes = NULL, @number_check = NULL, @saved_concat_limit = NULL;

-- 在编号末尾加标记再匹配，排除结尾换行。独立流水上限与 Java 正 long 一致。
ALTER TABLE catalog_listing ADD CONSTRAINT chk_listing_number CHECK (
    REGEXP_LIKE(CONCAT(sale_product_no, '!'), '^SAL-[1-9][0-9]{12}!$', 'c'));

ALTER TABLE catalog_promo_gift_rule ADD CONSTRAINT chk_gift_rule_number CHECK (
    (CAST(rule_type AS BINARY) = CAST('DEFAULT_GIFT' AS BINARY)
        AND CAST(rule_no AS BINARY) = CAST('PR-DEFAULT-MINI_PROGRAM' AS BINARY))
    OR (CAST(rule_type AS BINARY) = CAST('PRODUCT_GIFT' AS BINARY)
        AND REGEXP_LIKE(CONCAT(rule_no, '!'), '^PR-([0-9]{3}|[1-9][0-9]{3,18})!$', 'c')
        AND rule_no <> 'PR-000'
        AND (CHAR_LENGTH(rule_no) < 22 OR CAST(SUBSTRING(rule_no, 4) AS BINARY) <= CAST('9223372036854775807' AS BINARY))));

ALTER TABLE contract_order_agreement ADD CONSTRAINT chk_contract_order_number CHECK (
    REGEXP_LIKE(CONCAT(order_no, '!'), '^DD[1-9][0-9]{0,18}!$', 'c')
    AND (CHAR_LENGTH(order_no) < 21 OR CAST(SUBSTRING(order_no, 3) AS BINARY) <= CAST('9223372036854775807' AS BINARY))
    AND CAST(contract_no AS BINARY) = CAST(CONCAT('HT', SUBSTRING(order_no, 3)) AS BINARY));

ALTER TABLE credit_reservation ADD CONSTRAINT chk_reservation_order_number CHECK (
    REGEXP_LIKE(CONCAT(order_no, '!'), '^DD[1-9][0-9]{0,18}!$', 'c')
    AND (CHAR_LENGTH(order_no) < 21 OR CAST(SUBSTRING(order_no, 3) AS BINARY) <= CAST('9223372036854775807' AS BINARY)));

ALTER TABLE finance_receipt ADD CONSTRAINT chk_receipt_number CHECK (
    id > 0 AND CAST(receipt_no AS BINARY) = CAST(CONCAT('RCPT', id) AS BINARY));

ALTER TABLE finance_supplier_payment ADD CONSTRAINT chk_supplier_payment_number CHECK (
    id > 0 AND CAST(payment_no AS BINARY) = CAST(CONCAT('PMT', id) AS BINARY));

ALTER TABLE finance_invoice_request ADD CONSTRAINT chk_invoice_request_number CHECK (
    REGEXP_LIKE(CONCAT(request_no, '!'), '^KP[1-9][0-9]{0,18}!$', 'c')
    AND (CHAR_LENGTH(request_no) < 21 OR CAST(SUBSTRING(request_no, 3) AS BINARY) <= CAST('9223372036854775807' AS BINARY)));

ALTER TABLE finance_invoice_document ADD CONSTRAINT chk_invoice_document_number CHECK (
    REGEXP_LIKE(CONCAT(invoice_no, '!'), '^FP[1-9][0-9]{0,18}!$', 'c')
    AND (CHAR_LENGTH(invoice_no) < 21 OR CAST(SUBSTRING(invoice_no, 3) AS BINARY) <= CAST('9223372036854775807' AS BINARY)));

ALTER TABLE finance_supplier_invoice ADD CONSTRAINT chk_supplier_invoice_internal_no CHECK (
    REGEXP_LIKE(CONCAT(invoice_no, '!'), '^FP[1-9][0-9]{0,18}!$', 'c')
    AND (CHAR_LENGTH(invoice_no) < 21 OR CAST(SUBSTRING(invoice_no, 3) AS BINARY) <= CAST('9223372036854775807' AS BINARY)));
