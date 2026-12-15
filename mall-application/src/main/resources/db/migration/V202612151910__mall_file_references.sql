-- 第一步。保留旧对象键供滚动升级，现有文件仅回填对象键，历史 URL 未知时保持空串。
-- 新服务只写 JSON 引用。迁移不改变历史行的业务版本和修改时间。

ALTER TABLE catalog_listing_image
    MODIFY COLUMN file_key VARCHAR(512) NULL COMMENT '受控图片Key',
    ADD COLUMN file_ref JSON NULL
        COMMENT '商品图片引用，file_key 为公桶对象键，url 为公开访问地址，历史地址未知时为空串' AFTER file_key;

UPDATE catalog_listing_image
SET file_ref = JSON_OBJECT('file_key', file_key, 'url', ''),
    updated_at = updated_at
WHERE file_ref IS NULL AND CHAR_LENGTH(TRIM(file_key)) > 0;

ALTER TABLE trade_order_item
    ADD COLUMN cover_file_snapshot JSON NULL
        COMMENT '成交时商品封面引用快照，file_key 为公桶对象键，url 为成交时公开访问地址，历史地址未知时为空串' AFTER cover_file_key_snapshot;

UPDATE trade_order_item
SET cover_file_snapshot = JSON_OBJECT('file_key', cover_file_key_snapshot, 'url', ''),
    updated_at = updated_at
WHERE cover_file_snapshot IS NULL AND CHAR_LENGTH(TRIM(cover_file_key_snapshot)) > 0;

ALTER TABLE aftersale_evidence
    MODIFY COLUMN file_key VARCHAR(512) NULL COMMENT '受控图片Key',
    ADD COLUMN file_ref JSON NULL
        COMMENT '售后举证文件引用，file_key 为私桶对象键，url 固定为空串，读取时按权限签发' AFTER file_key;

UPDATE aftersale_evidence
SET file_ref = JSON_OBJECT('file_key', file_key, 'url', ''),
    updated_at = updated_at
WHERE file_ref IS NULL AND CHAR_LENGTH(TRIM(file_key)) > 0;

ALTER TABLE finance_invoice_file_version
    MODIFY COLUMN file_key VARCHAR(512) NULL COMMENT '受控文件Key',
    ADD COLUMN file_ref JSON NULL
        COMMENT '开票文件版本引用，file_key 为私桶对象键，url 固定为空串，读取时按权限签发' AFTER file_key;

UPDATE finance_invoice_file_version
SET file_ref = JSON_OBJECT('file_key', file_key, 'url', ''),
    updated_at = updated_at
WHERE file_ref IS NULL AND CHAR_LENGTH(TRIM(file_key)) > 0;

ALTER TABLE finance_receipt_attachment
    MODIFY COLUMN file_key VARCHAR(512) NULL COMMENT '受控凭证Key',
    ADD COLUMN file_ref JSON NULL
        COMMENT '收款凭证引用，file_key 为私桶对象键，url 固定为空串，读取时按权限签发' AFTER file_key;

UPDATE finance_receipt_attachment
SET file_ref = JSON_OBJECT('file_key', file_key, 'url', ''),
    updated_at = updated_at
WHERE file_ref IS NULL AND CHAR_LENGTH(TRIM(file_key)) > 0;

ALTER TABLE finance_supplier_invoice
    MODIFY COLUMN file_key VARCHAR(512) NULL COMMENT '发票图片/PDF文件Key',
    ADD COLUMN file_ref JSON NULL
        COMMENT '供应商发票文件引用，file_key 为私桶对象键，url 固定为空串，读取时按权限签发' AFTER file_key;

UPDATE finance_supplier_invoice
SET file_ref = JSON_OBJECT('file_key', file_key, 'url', ''),
    updated_at = updated_at
WHERE file_ref IS NULL AND CHAR_LENGTH(TRIM(file_key)) > 0;

ALTER TABLE finance_supplier_payment_voucher
    MODIFY COLUMN file_key VARCHAR(512) NULL COMMENT '受控凭证Key',
    ADD COLUMN file_ref JSON NULL
        COMMENT '供应商付款凭证引用，file_key 为私桶对象键，url 固定为空串，读取时按权限签发' AFTER file_key;

UPDATE finance_supplier_payment_voucher
SET file_ref = JSON_OBJECT('file_key', file_key, 'url', ''),
    updated_at = updated_at
WHERE file_ref IS NULL AND CHAR_LENGTH(TRIM(file_key)) > 0;

ALTER TABLE contract_order_agreement
    ADD COLUMN signature_image JSON NULL
        COMMENT '手写签名图片引用，file_key 为私桶对象键，url 固定为空串，读取时按权限签发' AFTER signature_image_key,
    ADD COLUMN signed_pdf JSON NULL
        COMMENT '已签署合同 PDF 引用，file_key 为私桶对象键，url 固定为空串，读取时按权限签发' AFTER signed_pdf_key;

UPDATE contract_order_agreement
SET signature_image = JSON_OBJECT('file_key', signature_image_key, 'url', ''),
    updated_at = updated_at
WHERE signature_image IS NULL AND CHAR_LENGTH(TRIM(signature_image_key)) > 0;

UPDATE contract_order_agreement
SET signed_pdf = JSON_OBJECT('file_key', signed_pdf_key, 'url', ''),
    updated_at = updated_at
WHERE signed_pdf IS NULL AND CHAR_LENGTH(TRIM(signed_pdf_key)) > 0;

ALTER TABLE contract_template_version
    ADD COLUMN seal_image JSON NULL
        COMMENT '合同模板电子章图片引用，file_key 为私桶对象键，url 固定为空串，读取时按权限签发' AFTER seal_image_key;

UPDATE contract_template_version
SET seal_image = JSON_OBJECT('file_key', seal_image_key, 'url', ''),
    updated_at = updated_at
WHERE seal_image IS NULL AND CHAR_LENGTH(TRIM(seal_image_key)) > 0;
