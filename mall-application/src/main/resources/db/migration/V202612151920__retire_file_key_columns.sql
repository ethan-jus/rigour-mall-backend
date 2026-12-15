-- 第二步。待旧服务停止写入，确认新服务仅使用 JSON 引用后执行。
-- 非空旧键须与 JSON 的 file_key 逐字节一致。校验新写入的引用结构，并且禁止私桶引用留存访问地址。
-- 缺少原必填引用、迁移遗漏或内容不一致时，标量子查询返回两行，触发 MySQL 1242，在首条 ALTER 前停止。

SET @mall_file_references_ready = (
SELECT NOT EXISTS (
    SELECT 1 FROM catalog_listing_image
    WHERE file_ref IS NULL
       OR (CHAR_LENGTH(TRIM(file_key)) > 0 AND NOT (
        CAST(file_ref->>'$.file_key' AS BINARY) <=> CAST(file_key AS BINARY)
    ))
       OR (file_ref IS NOT NULL AND NOT COALESCE(
        JSON_TYPE(file_ref) = 'OBJECT' AND JSON_LENGTH(file_ref) = 2
        AND JSON_TYPE(file_ref->'$.file_key') = 'STRING'
        AND CHAR_LENGTH(TRIM(file_ref->>'$.file_key')) > 0
        AND JSON_TYPE(file_ref->'$.url') = 'STRING', 0
    ))
) AND NOT EXISTS (
    SELECT 1 FROM trade_order_item
    WHERE (CHAR_LENGTH(TRIM(cover_file_key_snapshot)) > 0 AND NOT (
        CAST(cover_file_snapshot->>'$.file_key' AS BINARY) <=> CAST(cover_file_key_snapshot AS BINARY)
    ))
       OR (cover_file_snapshot IS NOT NULL AND NOT COALESCE(
        JSON_TYPE(cover_file_snapshot) = 'OBJECT' AND JSON_LENGTH(cover_file_snapshot) = 2
        AND JSON_TYPE(cover_file_snapshot->'$.file_key') = 'STRING'
        AND CHAR_LENGTH(TRIM(cover_file_snapshot->>'$.file_key')) > 0
        AND JSON_TYPE(cover_file_snapshot->'$.url') = 'STRING', 0
    ))
) AND NOT EXISTS (
    SELECT 1 FROM aftersale_evidence
    WHERE file_ref IS NULL
       OR (CHAR_LENGTH(TRIM(file_key)) > 0 AND NOT (
        CAST(file_ref->>'$.file_key' AS BINARY) <=> CAST(file_key AS BINARY)
    ))
       OR (file_ref IS NOT NULL AND NOT COALESCE(
        JSON_TYPE(file_ref) = 'OBJECT' AND JSON_LENGTH(file_ref) = 2
        AND JSON_TYPE(file_ref->'$.file_key') = 'STRING'
        AND CHAR_LENGTH(TRIM(file_ref->>'$.file_key')) > 0
        AND JSON_TYPE(file_ref->'$.url') = 'STRING'
        AND CHAR_LENGTH(file_ref->>'$.url') = 0, 0
    ))
) AND NOT EXISTS (
    SELECT 1 FROM finance_invoice_file_version
    WHERE file_ref IS NULL
       OR (CHAR_LENGTH(TRIM(file_key)) > 0 AND NOT (
        CAST(file_ref->>'$.file_key' AS BINARY) <=> CAST(file_key AS BINARY)
    ))
       OR (file_ref IS NOT NULL AND NOT COALESCE(
        JSON_TYPE(file_ref) = 'OBJECT' AND JSON_LENGTH(file_ref) = 2
        AND JSON_TYPE(file_ref->'$.file_key') = 'STRING'
        AND CHAR_LENGTH(TRIM(file_ref->>'$.file_key')) > 0
        AND JSON_TYPE(file_ref->'$.url') = 'STRING'
        AND CHAR_LENGTH(file_ref->>'$.url') = 0, 0
    ))
) AND NOT EXISTS (
    SELECT 1 FROM finance_receipt_attachment
    WHERE file_ref IS NULL
       OR (CHAR_LENGTH(TRIM(file_key)) > 0 AND NOT (
        CAST(file_ref->>'$.file_key' AS BINARY) <=> CAST(file_key AS BINARY)
    ))
       OR (file_ref IS NOT NULL AND NOT COALESCE(
        JSON_TYPE(file_ref) = 'OBJECT' AND JSON_LENGTH(file_ref) = 2
        AND JSON_TYPE(file_ref->'$.file_key') = 'STRING'
        AND CHAR_LENGTH(TRIM(file_ref->>'$.file_key')) > 0
        AND JSON_TYPE(file_ref->'$.url') = 'STRING'
        AND CHAR_LENGTH(file_ref->>'$.url') = 0, 0
    ))
) AND NOT EXISTS (
    SELECT 1 FROM finance_supplier_invoice
    WHERE file_ref IS NULL
       OR (CHAR_LENGTH(TRIM(file_key)) > 0 AND NOT (
        CAST(file_ref->>'$.file_key' AS BINARY) <=> CAST(file_key AS BINARY)
    ))
       OR (file_ref IS NOT NULL AND NOT COALESCE(
        JSON_TYPE(file_ref) = 'OBJECT' AND JSON_LENGTH(file_ref) = 2
        AND JSON_TYPE(file_ref->'$.file_key') = 'STRING'
        AND CHAR_LENGTH(TRIM(file_ref->>'$.file_key')) > 0
        AND JSON_TYPE(file_ref->'$.url') = 'STRING'
        AND CHAR_LENGTH(file_ref->>'$.url') = 0, 0
    ))
) AND NOT EXISTS (
    SELECT 1 FROM finance_supplier_payment_voucher
    WHERE file_ref IS NULL
       OR (CHAR_LENGTH(TRIM(file_key)) > 0 AND NOT (
        CAST(file_ref->>'$.file_key' AS BINARY) <=> CAST(file_key AS BINARY)
    ))
       OR (file_ref IS NOT NULL AND NOT COALESCE(
        JSON_TYPE(file_ref) = 'OBJECT' AND JSON_LENGTH(file_ref) = 2
        AND JSON_TYPE(file_ref->'$.file_key') = 'STRING'
        AND CHAR_LENGTH(TRIM(file_ref->>'$.file_key')) > 0
        AND JSON_TYPE(file_ref->'$.url') = 'STRING'
        AND CHAR_LENGTH(file_ref->>'$.url') = 0, 0
    ))
) AND NOT EXISTS (
    SELECT 1 FROM contract_order_agreement
    WHERE (CHAR_LENGTH(TRIM(signature_image_key)) > 0 AND NOT (
        CAST(signature_image->>'$.file_key' AS BINARY) <=> CAST(signature_image_key AS BINARY)
    ))
       OR (signature_image IS NOT NULL AND NOT COALESCE(
        JSON_TYPE(signature_image) = 'OBJECT' AND JSON_LENGTH(signature_image) = 2
        AND JSON_TYPE(signature_image->'$.file_key') = 'STRING'
        AND CHAR_LENGTH(TRIM(signature_image->>'$.file_key')) > 0
        AND JSON_TYPE(signature_image->'$.url') = 'STRING'
        AND CHAR_LENGTH(signature_image->>'$.url') = 0, 0
    ))
       OR (CHAR_LENGTH(TRIM(signed_pdf_key)) > 0 AND NOT (
        CAST(signed_pdf->>'$.file_key' AS BINARY) <=> CAST(signed_pdf_key AS BINARY)
    ))
       OR (signed_pdf IS NOT NULL AND NOT COALESCE(
        JSON_TYPE(signed_pdf) = 'OBJECT' AND JSON_LENGTH(signed_pdf) = 2
        AND JSON_TYPE(signed_pdf->'$.file_key') = 'STRING'
        AND CHAR_LENGTH(TRIM(signed_pdf->>'$.file_key')) > 0
        AND JSON_TYPE(signed_pdf->'$.url') = 'STRING'
        AND CHAR_LENGTH(signed_pdf->>'$.url') = 0, 0
    ))
) AND NOT EXISTS (
    SELECT 1 FROM contract_template_version
    WHERE (CHAR_LENGTH(TRIM(seal_image_key)) > 0 AND NOT (
        CAST(seal_image->>'$.file_key' AS BINARY) <=> CAST(seal_image_key AS BINARY)
    ))
       OR (seal_image IS NOT NULL AND NOT COALESCE(
        JSON_TYPE(seal_image) = 'OBJECT' AND JSON_LENGTH(seal_image) = 2
        AND JSON_TYPE(seal_image->'$.file_key') = 'STRING'
        AND CHAR_LENGTH(TRIM(seal_image->>'$.file_key')) > 0
        AND JSON_TYPE(seal_image->'$.url') = 'STRING'
        AND CHAR_LENGTH(seal_image->>'$.url') = 0, 0
    ))
)
);

SET @mall_file_references_verified = (
    SELECT 1
    UNION ALL
    SELECT 0 WHERE NOT (@mall_file_references_ready <=> 1)
);

ALTER TABLE catalog_listing_image
    DROP COLUMN file_key,
    MODIFY COLUMN file_ref JSON NOT NULL
        COMMENT '商品图片引用，file_key 为公桶对象键，url 为公开访问地址，历史地址未知时为空串';

ALTER TABLE trade_order_item
    DROP COLUMN cover_file_key_snapshot;

ALTER TABLE aftersale_evidence
    DROP COLUMN file_key,
    MODIFY COLUMN file_ref JSON NOT NULL
        COMMENT '售后举证文件引用，file_key 为私桶对象键，url 固定为空串，读取时按权限签发';

ALTER TABLE finance_invoice_file_version
    DROP COLUMN file_key,
    MODIFY COLUMN file_ref JSON NOT NULL
        COMMENT '开票文件版本引用，file_key 为私桶对象键，url 固定为空串，读取时按权限签发';

ALTER TABLE finance_receipt_attachment
    DROP COLUMN file_key,
    MODIFY COLUMN file_ref JSON NOT NULL
        COMMENT '收款凭证引用，file_key 为私桶对象键，url 固定为空串，读取时按权限签发';

ALTER TABLE finance_supplier_invoice
    DROP COLUMN file_key,
    MODIFY COLUMN file_ref JSON NOT NULL
        COMMENT '供应商发票文件引用，file_key 为私桶对象键，url 固定为空串，读取时按权限签发';

ALTER TABLE finance_supplier_payment_voucher
    DROP COLUMN file_key,
    MODIFY COLUMN file_ref JSON NOT NULL
        COMMENT '供应商付款凭证引用，file_key 为私桶对象键，url 固定为空串，读取时按权限签发';

ALTER TABLE contract_order_agreement
    DROP COLUMN signature_image_key,
    DROP COLUMN signed_pdf_key;

ALTER TABLE contract_template_version
    DROP COLUMN seal_image_key;
