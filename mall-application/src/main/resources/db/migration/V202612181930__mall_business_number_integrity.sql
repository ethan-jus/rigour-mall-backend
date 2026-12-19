-- 应用分配的独立业务号不等同于该表主键。比较按字节进行，拒绝小写、尾空格和全角字符。
-- 升级前的旧号（含归档行）只允许按原主键和原编号继续使用，不能将记录改号或让新行借用。
-- 将原主键与编号的摘要固化到 CHECK，不对原始业务字符串拼 SQL，不按时间、前缀或删除状态豁免。
SET @saved_concat_limit = @@SESSION.group_concat_max_len;
SET SESSION group_concat_max_len = 16777216;

SELECT GROUP_CONCAT(id ORDER BY id), GROUP_CONCAT(QUOTE(SHA2(CONCAT(id, ':', HEX(sale_product_no)), 256)) ORDER BY id)
INTO @legacy_ids, @legacy_codes FROM catalog_listing
WHERE NOT (id BETWEEN 1 AND 9223372036854775807 AND CAST(sale_product_no AS BINARY) = CAST(CONCAT('ZS', id) AS BINARY));
SET @number_check = CONCAT(
    'ALTER TABLE catalog_listing ADD CONSTRAINT chk_listing_number CHECK (',
    IF(@legacy_codes IS NULL, '', CONCAT(
        'SHA2(CONCAT(id, '':'', HEX(sale_product_no)), 256) IN (', @legacy_codes, ') OR id NOT IN (', @legacy_ids, ') AND ')),
    '(',
    'id BETWEEN 1 AND 9223372036854775807 AND CAST(sale_product_no AS BINARY) = CAST(CONCAT(''ZS'', id) AS BINARY) ',
    '))');
PREPARE check_stmt FROM @number_check;
EXECUTE check_stmt;
DEALLOCATE PREPARE check_stmt;

SELECT GROUP_CONCAT(id ORDER BY id), GROUP_CONCAT(QUOTE(SHA2(CONCAT(id, ':', HEX(rule_no), ':', HEX(rule_type), ':', HEX(channel_code)), 256)) ORDER BY id)
INTO @legacy_ids, @legacy_codes FROM catalog_promo_gift_rule
WHERE NOT (CAST(channel_code AS BINARY) = CAST('MINI_PROGRAM' AS BINARY)
    AND ((CAST(rule_type AS BINARY) = CAST('DEFAULT_GIFT' AS BINARY)
        AND CAST(rule_no AS BINARY) = CAST('PR-DEFAULT-MINI_PROGRAM' AS BINARY))
        OR (CAST(rule_type AS BINARY) = CAST('PRODUCT_GIFT' AS BINARY)
        AND id BETWEEN 1 AND 9223372036854775807 AND CAST(rule_no AS BINARY) = CAST(CONCAT('MZ', id) AS BINARY))));
SET @number_check = CONCAT(
    'ALTER TABLE catalog_promo_gift_rule ADD CONSTRAINT chk_gift_rule_number CHECK (',
    IF(@legacy_codes IS NULL, '', CONCAT(
        'SHA2(CONCAT(id, '':'', HEX(rule_no), '':'', HEX(rule_type), '':'', HEX(channel_code)), 256) IN (', @legacy_codes, ') OR id NOT IN (', @legacy_ids, ') AND ')),
    '(',
    'CAST(channel_code AS BINARY) = CAST(''MINI_PROGRAM'' AS BINARY) ',
    '    AND ((CAST(rule_type AS BINARY) = CAST(''DEFAULT_GIFT'' AS BINARY) ',
    '        AND CAST(rule_no AS BINARY) = CAST(''PR-DEFAULT-MINI_PROGRAM'' AS BINARY)) ',
    '        OR (CAST(rule_type AS BINARY) = CAST(''PRODUCT_GIFT'' AS BINARY) ',
    '        AND id BETWEEN 1 AND 9223372036854775807 AND CAST(rule_no AS BINARY) = CAST(CONCAT(''MZ'', id) AS BINARY))) ',
    '))');
PREPARE check_stmt FROM @number_check;
EXECUTE check_stmt;
DEALLOCATE PREPARE check_stmt;

SELECT GROUP_CONCAT(id ORDER BY id), GROUP_CONCAT(QUOTE(SHA2(CONCAT(id, ':', HEX(rule_code)), 256)) ORDER BY id)
INTO @legacy_ids, @legacy_codes FROM catalog_cash_discount_rule
WHERE NOT (id BETWEEN 1 AND 9223372036854775807 AND CAST(rule_code AS BINARY) = CAST(CONCAT('CD', id) AS BINARY));
SET @number_check = CONCAT(
    'ALTER TABLE catalog_cash_discount_rule ADD CONSTRAINT chk_cash_discount_number CHECK (',
    IF(@legacy_codes IS NULL, '', CONCAT(
        'SHA2(CONCAT(id, '':'', HEX(rule_code)), 256) IN (', @legacy_codes, ') OR id NOT IN (', @legacy_ids, ') AND ')),
    '(',
    'id BETWEEN 1 AND 9223372036854775807 AND CAST(rule_code AS BINARY) = CAST(CONCAT(''CD'', id) AS BINARY) ',
    '))');
PREPARE check_stmt FROM @number_check;
EXECUTE check_stmt;
DEALLOCATE PREPARE check_stmt;

SELECT GROUP_CONCAT(id ORDER BY id), GROUP_CONCAT(QUOTE(SHA2(CONCAT(id, ':', HEX(term_code), ':', IFNULL(HEX(contract_template_code), '-')), 256)) ORDER BY id)
INTO @legacy_ids, @legacy_codes FROM credit_payment_term_option
WHERE NOT (id BETWEEN 1 AND 9223372036854775807 AND CAST(term_code AS BINARY) = CAST(CONCAT('ZQ', id) AS BINARY)
    AND contract_template_code IS NOT NULL
    AND CAST(contract_template_code AS BINARY) = CAST(CONCAT('MB', id) AS BINARY));
SET @number_check = CONCAT(
    'ALTER TABLE credit_payment_term_option ADD CONSTRAINT chk_credit_term_number CHECK (',
    IF(@legacy_codes IS NULL, '', CONCAT(
        'SHA2(CONCAT(id, '':'', HEX(term_code), '':'', IFNULL(HEX(contract_template_code), ''-'')), 256) IN (', @legacy_codes, ') OR id NOT IN (', @legacy_ids, ') AND ')),
    '(',
    'id BETWEEN 1 AND 9223372036854775807 AND CAST(term_code AS BINARY) = CAST(CONCAT(''ZQ'', id) AS BINARY) ',
    '    AND contract_template_code IS NOT NULL ',
    '    AND CAST(contract_template_code AS BINARY) = CAST(CONCAT(''MB'', id) AS BINARY) ',
    '))');
PREPARE check_stmt FROM @number_check;
EXECUTE check_stmt;
DEALLOCATE PREPARE check_stmt;

SELECT GROUP_CONCAT(id ORDER BY id), GROUP_CONCAT(QUOTE(SHA2(CONCAT(id, ':', HEX(template_code)), 256)) ORDER BY id)
INTO @legacy_ids, @legacy_codes FROM contract_template_profile
WHERE NOT (REGEXP_LIKE(CONCAT(template_code, '!'), '^MB[1-9][0-9]{0,18}!$', 'c')
    AND (CHAR_LENGTH(template_code) < 21 OR CAST(SUBSTRING(template_code, 3) AS BINARY) <= CAST('9223372036854775807' AS BINARY)));
SET @number_check = CONCAT(
    'ALTER TABLE contract_template_profile ADD CONSTRAINT chk_contract_template_number CHECK (',
    IF(@legacy_codes IS NULL, '', CONCAT(
        'SHA2(CONCAT(id, '':'', HEX(template_code)), 256) IN (', @legacy_codes, ') OR id NOT IN (', @legacy_ids, ') AND ')),
    '(',
    'REGEXP_LIKE(CONCAT(template_code, ''!''), ''^MB[1-9][0-9]{0,18}!$'', ''c'') ',
    '    AND (CHAR_LENGTH(template_code) < 21 OR CAST(SUBSTRING(template_code, 3) AS BINARY) <= CAST(''9223372036854775807'' AS BINARY)) ',
    '))');
PREPARE check_stmt FROM @number_check;
EXECUTE check_stmt;
DEALLOCATE PREPARE check_stmt;

SELECT GROUP_CONCAT(id ORDER BY id), GROUP_CONCAT(QUOTE(SHA2(CONCAT(id, ':', HEX(receivable_no)), 256)) ORDER BY id)
INTO @legacy_ids, @legacy_codes FROM finance_receivable
WHERE NOT (id BETWEEN 1 AND 9223372036854775807 AND CAST(receivable_no AS BINARY) = CAST(CONCAT('AR', id) AS BINARY));
SET @number_check = CONCAT(
    'ALTER TABLE finance_receivable ADD CONSTRAINT chk_receivable_number CHECK (',
    IF(@legacy_codes IS NULL, '', CONCAT(
        'SHA2(CONCAT(id, '':'', HEX(receivable_no)), 256) IN (', @legacy_codes, ') OR id NOT IN (', @legacy_ids, ') AND ')),
    '(',
    'id BETWEEN 1 AND 9223372036854775807 AND CAST(receivable_no AS BINARY) = CAST(CONCAT(''AR'', id) AS BINARY) ',
    '))');
PREPARE check_stmt FROM @number_check;
EXECUTE check_stmt;
DEALLOCATE PREPARE check_stmt;

SELECT GROUP_CONCAT(id ORDER BY id), GROUP_CONCAT(QUOTE(SHA2(CONCAT(id, ':', HEX(payable_no)), 256)) ORDER BY id)
INTO @legacy_ids, @legacy_codes FROM finance_supplier_payable
WHERE NOT (id BETWEEN 1 AND 9223372036854775807 AND CAST(payable_no AS BINARY) = CAST(CONCAT('AP', id) AS BINARY));
SET @number_check = CONCAT(
    'ALTER TABLE finance_supplier_payable ADD CONSTRAINT chk_supplier_payable_number CHECK (',
    IF(@legacy_codes IS NULL, '', CONCAT(
        'SHA2(CONCAT(id, '':'', HEX(payable_no)), 256) IN (', @legacy_codes, ') OR id NOT IN (', @legacy_ids, ') AND ')),
    '(',
    'id BETWEEN 1 AND 9223372036854775807 AND CAST(payable_no AS BINARY) = CAST(CONCAT(''AP'', id) AS BINARY) ',
    '))');
PREPARE check_stmt FROM @number_check;
EXECUTE check_stmt;
DEALLOCATE PREPARE check_stmt;

SELECT GROUP_CONCAT(id ORDER BY id), GROUP_CONCAT(QUOTE(SHA2(CONCAT(id, ':', HEX(receipt_no), ':', IFNULL(HEX(bank_serial_no), '-')), 256)) ORDER BY id)
INTO @legacy_ids, @legacy_codes FROM finance_receipt
WHERE NOT (id BETWEEN 1 AND 9223372036854775807 AND CAST(receipt_no AS BINARY) = CAST(CONCAT('SK', id) AS BINARY)
    AND bank_serial_no IS NOT NULL AND CHAR_LENGTH(bank_serial_no) BETWEEN 1 AND 128
    AND NOT REGEXP_LIKE(bank_serial_no, '[[:space:][:cntrl:]]'));
SET @number_check = CONCAT(
    'ALTER TABLE finance_receipt ADD CONSTRAINT chk_receipt_number CHECK (',
    IF(@legacy_codes IS NULL, '', CONCAT(
        'SHA2(CONCAT(id, '':'', HEX(receipt_no), '':'', IFNULL(HEX(bank_serial_no), ''-'')), 256) IN (', @legacy_codes, ') OR id NOT IN (', @legacy_ids, ') AND ')),
    '(',
    'id BETWEEN 1 AND 9223372036854775807 AND CAST(receipt_no AS BINARY) = CAST(CONCAT(''SK'', id) AS BINARY) ',
    '    AND bank_serial_no IS NOT NULL AND CHAR_LENGTH(bank_serial_no) BETWEEN 1 AND 128 ',
    '    AND NOT REGEXP_LIKE(bank_serial_no, ''[[:space:][:cntrl:]]'') ',
    '))');
PREPARE check_stmt FROM @number_check;
EXECUTE check_stmt;
DEALLOCATE PREPARE check_stmt;

SELECT GROUP_CONCAT(id ORDER BY id), GROUP_CONCAT(QUOTE(SHA2(CONCAT(id, ':', HEX(payment_no), ':', IFNULL(HEX(bank_serial_no), '-')), 256)) ORDER BY id)
INTO @legacy_ids, @legacy_codes FROM finance_supplier_payment
WHERE NOT (id BETWEEN 1 AND 9223372036854775807 AND CAST(payment_no AS BINARY) = CAST(CONCAT('FK', id) AS BINARY)
    AND bank_serial_no IS NOT NULL AND CHAR_LENGTH(bank_serial_no) BETWEEN 1 AND 128
    AND NOT REGEXP_LIKE(bank_serial_no, '[[:space:][:cntrl:]]'));
SET @number_check = CONCAT(
    'ALTER TABLE finance_supplier_payment ADD CONSTRAINT chk_supplier_payment_number CHECK (',
    IF(@legacy_codes IS NULL, '', CONCAT(
        'SHA2(CONCAT(id, '':'', HEX(payment_no), '':'', IFNULL(HEX(bank_serial_no), ''-'')), 256) IN (', @legacy_codes, ') OR id NOT IN (', @legacy_ids, ') AND ')),
    '(',
    'id BETWEEN 1 AND 9223372036854775807 AND CAST(payment_no AS BINARY) = CAST(CONCAT(''FK'', id) AS BINARY) ',
    '    AND bank_serial_no IS NOT NULL AND CHAR_LENGTH(bank_serial_no) BETWEEN 1 AND 128 ',
    '    AND NOT REGEXP_LIKE(bank_serial_no, ''[[:space:][:cntrl:]]'') ',
    '))');
PREPARE check_stmt FROM @number_check;
EXECUTE check_stmt;
DEALLOCATE PREPARE check_stmt;

SELECT GROUP_CONCAT(id ORDER BY id), GROUP_CONCAT(QUOTE(SHA2(CONCAT(id, ':', HEX(challenge_no)), 256)) ORDER BY id)
INTO @legacy_ids, @legacy_codes FROM trade_club_order_verification
WHERE NOT (REGEXP_LIKE(CONCAT(challenge_no, '!'), '^[a-f0-9]{32}!$', 'c'));
SET @number_check = CONCAT(
    'ALTER TABLE trade_club_order_verification ADD CONSTRAINT chk_club_challenge_number CHECK (',
    IF(@legacy_codes IS NULL, '', CONCAT(
        'SHA2(CONCAT(id, '':'', HEX(challenge_no)), 256) IN (', @legacy_codes, ') OR id NOT IN (', @legacy_ids, ') AND ')),
    '(',
    'REGEXP_LIKE(CONCAT(challenge_no, ''!''), ''^[a-f0-9]{32}!$'', ''c'') ',
    '))');
PREPARE check_stmt FROM @number_check;
EXECUTE check_stmt;
DEALLOCATE PREPARE check_stmt;

SET SESSION group_concat_max_len = @saved_concat_limit;
SET @legacy_ids = NULL, @legacy_codes = NULL, @number_check = NULL, @saved_concat_limit = NULL;

-- 标记结尾以拒绝末尾换行。引用号和独立流水上限与 Java 正 long 一致。
ALTER TABLE trade_order ADD CONSTRAINT chk_trade_order_id_limit CHECK (
    id <= 9223372036854775807);

ALTER TABLE contract_order_agreement ADD CONSTRAINT chk_contract_order_number CHECK (
    REGEXP_LIKE(CONCAT(order_no, '!'), '^DD[1-9][0-9]{0,18}!$', 'c')
    AND (CHAR_LENGTH(order_no) < 21 OR CAST(SUBSTRING(order_no, 3) AS BINARY) <= CAST('9223372036854775807' AS BINARY))
    AND CAST(contract_no AS BINARY) = CAST(CONCAT('HT', SUBSTRING(order_no, 3)) AS BINARY));

ALTER TABLE trade_club_order_verification ADD CONSTRAINT chk_club_order_challenge CHECK (
    order_no IS NULL OR (REGEXP_LIKE(CONCAT(order_no, '!'), '^DD[1-9][0-9]{0,18}!$', 'c')
    AND (CHAR_LENGTH(order_no) < 21 OR CAST(SUBSTRING(order_no, 3) AS BINARY) <= CAST('9223372036854775807' AS BINARY))));

ALTER TABLE credit_reservation ADD CONSTRAINT chk_reservation_order_number CHECK (
    REGEXP_LIKE(CONCAT(order_no, '!'), '^DD[1-9][0-9]{0,18}!$', 'c')
    AND (CHAR_LENGTH(order_no) < 21 OR CAST(SUBSTRING(order_no, 3) AS BINARY) <= CAST('9223372036854775807' AS BINARY)));

ALTER TABLE credit_movement ADD CONSTRAINT chk_credit_movement_source CHECK (
    biz_type NOT IN ('RESERVE', 'REPAY')
    OR (order_no IS NOT NULL AND biz_no IS NOT NULL AND REGEXP_LIKE(CONCAT(order_no, '!'), '^DD[1-9][0-9]{0,18}!$', 'c')
    AND (CHAR_LENGTH(order_no) < 21 OR CAST(SUBSTRING(order_no, 3) AS BINARY) <= CAST('9223372036854775807' AS BINARY))
    AND ((biz_type = 'RESERVE' AND CAST(biz_no AS BINARY) = CAST(order_no AS BINARY))
        OR (biz_type = 'REPAY' AND REGEXP_LIKE(CONCAT(biz_no, '!'), '^AR[1-9][0-9]{0,18}!$', 'c')
    AND (CHAR_LENGTH(biz_no) < 21 OR CAST(SUBSTRING(biz_no, 3) AS BINARY) <= CAST('9223372036854775807' AS BINARY))))));

ALTER TABLE finance_receivable ADD CONSTRAINT chk_receivable_order_source CHECK (
    REGEXP_LIKE(CONCAT(order_no, '!'), '^DD[1-9][0-9]{0,18}!$', 'c')
    AND (CHAR_LENGTH(order_no) < 21 OR CAST(SUBSTRING(order_no, 3) AS BINARY) <= CAST('9223372036854775807' AS BINARY)));

ALTER TABLE finance_invoice_request ADD CONSTRAINT chk_invoice_request_number CHECK (
    REGEXP_LIKE(CONCAT(request_no, '!'), '^KP[1-9][0-9]{0,18}!$', 'c')
    AND (CHAR_LENGTH(request_no) < 21 OR CAST(SUBSTRING(request_no, 3) AS BINARY) <= CAST('9223372036854775807' AS BINARY)));

ALTER TABLE finance_invoice_document ADD CONSTRAINT chk_invoice_document_number CHECK (
    REGEXP_LIKE(CONCAT(invoice_no, '!'), '^FP[1-9][0-9]{0,18}!$', 'c')
    AND (CHAR_LENGTH(invoice_no) < 21 OR CAST(SUBSTRING(invoice_no, 3) AS BINARY) <= CAST('9223372036854775807' AS BINARY)));

ALTER TABLE finance_supplier_invoice ADD CONSTRAINT chk_supplier_invoice_internal_no CHECK (
    REGEXP_LIKE(CONCAT(invoice_no, '!'), '^FP[1-9][0-9]{0,18}!$', 'c')
    AND (CHAR_LENGTH(invoice_no) < 21 OR CAST(SUBSTRING(invoice_no, 3) AS BINARY) <= CAST('9223372036854775807' AS BINARY)));

ALTER TABLE finance_invoice_order ADD CONSTRAINT chk_invoice_request_source CHECK (
    REGEXP_LIKE(CONCAT(request_no, '!'), '^KP[1-9][0-9]{0,18}!$', 'c')
    AND (CHAR_LENGTH(request_no) < 21 OR CAST(SUBSTRING(request_no, 3) AS BINARY) <= CAST('9223372036854775807' AS BINARY))
    AND REGEXP_LIKE(CONCAT(order_no, '!'), '^DD[1-9][0-9]{0,18}!$', 'c')
    AND (CHAR_LENGTH(order_no) < 21 OR CAST(SUBSTRING(order_no, 3) AS BINARY) <= CAST('9223372036854775807' AS BINARY)));

ALTER TABLE finance_invoice_document_order ADD CONSTRAINT chk_invoice_document_source CHECK (
    REGEXP_LIKE(CONCAT(invoice_no, '!'), '^FP[1-9][0-9]{0,18}!$', 'c')
    AND (CHAR_LENGTH(invoice_no) < 21 OR CAST(SUBSTRING(invoice_no, 3) AS BINARY) <= CAST('9223372036854775807' AS BINARY))
    AND REGEXP_LIKE(CONCAT(order_no, '!'), '^DD[1-9][0-9]{0,18}!$', 'c')
    AND (CHAR_LENGTH(order_no) < 21 OR CAST(SUBSTRING(order_no, 3) AS BINARY) <= CAST('9223372036854775807' AS BINARY)));

-- 按页检查货架及买赠的历史订单引用，避免逐条扫描全部订单明细。
ALTER TABLE trade_order_item ADD INDEX idx_order_item_listing_no (sale_product_no);
ALTER TABLE trade_order_gift ADD INDEX idx_order_gift_rule_no (rule_no);
