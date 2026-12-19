-- 售后单锁定订单后一次性写入。只保存实购行，金额取成交快照，赠品及原运费不参与分摊。
CREATE TABLE finance_return_line (
    id BIGINT UNSIGNED NOT NULL COMMENT '财务退货分摊行雪花主键',
    order_no VARCHAR(32) NOT NULL COMMENT '原销售订单号',
    aftersale_no VARCHAR(32) NOT NULL COMMENT '退货退款售后单号',
    item_id BIGINT UNSIGNED NOT NULL COMMENT '原订单实购明细 ID',
    price_version_no INT NOT NULL COMMENT '核准时核对的原成交版本',
    return_qty INT NOT NULL COMMENT '本次验收合格基础件数',
    amount DECIMAL(18,2) NOT NULL COMMENT '本次折后分摊金额，单位元',
    version BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '并发版本',
    created_by BIGINT UNSIGNED NULL COMMENT '创建人，系统任务为空',
    updated_by BIGINT UNSIGNED NULL COMMENT '更新人，系统任务为空',
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间，UTC',
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间，UTC',
    deleted TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除标识',
    PRIMARY KEY (id),
    UNIQUE KEY uk_return_case_line (aftersale_no, item_id),
    KEY idx_return_order (order_no, item_id),
    CONSTRAINT chk_return_qty CHECK (id > 0 AND item_id > 0 AND price_version_no > 0 AND return_qty > 0 AND amount >= 0),
    CONSTRAINT chk_return_origin CHECK (REGEXP_LIKE(CONCAT(order_no, '!'),'^DD[1-9][0-9]{0,18}!$','c')
        AND (CHAR_LENGTH(order_no) < 21 OR CAST(SUBSTRING(order_no,3) AS BINARY) <= CAST('9223372036854775807' AS BINARY))
        AND REGEXP_LIKE(CONCAT(aftersale_no, '!'),'^SH[1-9][0-9]{0,18}!$','c')
        AND (CHAR_LENGTH(aftersale_no) < 21 OR CAST(SUBSTRING(aftersale_no,3) AS BINARY) <= CAST('9223372036854775807' AS BINARY)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='销售订单退货实购行分摊';

-- 仅限定商城销售支付与对应售后退款，不影响设备续约等其他业务。存量非标凭据绑定原记录。
SET @original_concat_limit = @@SESSION.group_concat_max_len;
SET SESSION group_concat_max_len = 16777216;
SELECT GROUP_CONCAT(id ORDER BY id), GROUP_CONCAT(QUOTE(SHA2(CONCAT(id, ':', HEX(txn_no)), 256)) ORDER BY id)
INTO @prior_ids, @prior_numbers FROM finance_payment_txn
WHERE NOT (NOT (biz_type = 'SALES_ORDER') OR (id BETWEEN 1 AND 9223372036854775807 AND CAST(txn_no AS BINARY) = CAST(CONCAT('ZF',id) AS BINARY)));
SET @apply_check = CONCAT(
    'ALTER TABLE finance_payment_txn ADD CONSTRAINT chk_sales_txn_no CHECK (',
    IF(@prior_numbers IS NULL, '', CONCAT(
        'SHA2(CONCAT(id, '':'', HEX(txn_no)), 256) IN (',@prior_numbers,') OR id NOT IN (',@prior_ids,') AND ')),
    '(NOT (biz_type = ''SALES_ORDER'') OR (id BETWEEN 1 AND 9223372036854775807 AND CAST(txn_no AS BINARY) = CAST(CONCAT(''ZF'',id) AS BINARY))))');
PREPARE sales_check FROM @apply_check;
EXECUTE sales_check;
DEALLOCATE PREPARE sales_check;
SELECT GROUP_CONCAT(id ORDER BY id), GROUP_CONCAT(QUOTE(SHA2(CONCAT(id, ':', HEX(refund_no)), 256)) ORDER BY id)
INTO @prior_ids, @prior_numbers FROM finance_refund_txn
WHERE NOT (NOT (payment_txn_no LIKE 'ZF%' OR (aftersale_no IS NOT NULL AND aftersale_no LIKE 'SH%')) OR (id BETWEEN 1 AND 9223372036854775807 AND CAST(refund_no AS BINARY) = CAST(CONCAT('TK',id) AS BINARY)));
SET @apply_check = CONCAT(
    'ALTER TABLE finance_refund_txn ADD CONSTRAINT chk_sales_refund_no CHECK (',
    IF(@prior_numbers IS NULL, '', CONCAT(
        'SHA2(CONCAT(id, '':'', HEX(refund_no)), 256) IN (',@prior_numbers,') OR id NOT IN (',@prior_ids,') AND ')),
    '(NOT (payment_txn_no LIKE ''ZF%'' OR (aftersale_no IS NOT NULL AND aftersale_no LIKE ''SH%'')) OR (id BETWEEN 1 AND 9223372036854775807 AND CAST(refund_no AS BINARY) = CAST(CONCAT(''TK'',id) AS BINARY))))');
PREPARE sales_check FROM @apply_check;
EXECUTE sales_check;
DEALLOCATE PREPARE sales_check;
SET SESSION group_concat_max_len = @original_concat_limit;
