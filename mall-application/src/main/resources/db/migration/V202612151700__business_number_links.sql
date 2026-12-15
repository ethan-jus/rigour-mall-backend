-- 已发布的 ID 保留用于旧实例兼容和权限校验。业务编号由主档或单据提供，不拼接、不覆盖历史快照。
-- 仅做逻辑引用，报价版本按订单号和序号联合定位，合同版本按模板编码和序号联合定位。
-- 无有效来源时保留空值，不能把 ID 转成字符串冒充业务编号。

ALTER TABLE aftersale_event
    ADD COLUMN aftersale_no VARCHAR(32) NULL COMMENT '售后单号，逻辑关联 aftersale_request.aftersale_no' AFTER aftersale_id,
    ADD KEY idx_aftersale_event_aftersale_no (aftersale_no);

UPDATE aftersale_event src
LEFT JOIN aftersale_request ref1 ON ref1.id = src.aftersale_id
SET src.aftersale_no = COALESCE(src.aftersale_no, ref1.aftersale_no),
    src.updated_at = src.updated_at
WHERE (src.aftersale_no IS NULL AND ref1.aftersale_no IS NOT NULL);

ALTER TABLE aftersale_evidence
    ADD COLUMN aftersale_no VARCHAR(32) NULL COMMENT '售后单号，逻辑关联 aftersale_request.aftersale_no' AFTER aftersale_id,
    ADD KEY idx_aftersale_evidence_aftersale_no (aftersale_no);

UPDATE aftersale_evidence src
LEFT JOIN aftersale_request ref1 ON ref1.id = src.aftersale_id
SET src.aftersale_no = COALESCE(src.aftersale_no, ref1.aftersale_no),
    src.updated_at = src.updated_at
WHERE (src.aftersale_no IS NULL AND ref1.aftersale_no IS NOT NULL);

ALTER TABLE aftersale_request
    ADD COLUMN order_no VARCHAR(32) NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no' AFTER order_id,
    ADD KEY idx_aftersale_request_order_no (order_no),
    ADD COLUMN user_no VARCHAR(32) NULL COMMENT '用户编号，逻辑关联 identity_user.user_no' AFTER user_id,
    ADD KEY idx_aftersale_request_user_no (user_no),
    ADD COLUMN club_code VARCHAR(64) NULL COMMENT '俱乐部编码，逻辑关联 customer_club.club_code' AFTER club_id,
    ADD KEY idx_aftersale_request_club_code (club_code);

UPDATE aftersale_request src
LEFT JOIN trade_order ref1 ON ref1.id = src.order_id
LEFT JOIN identity_user ref2 ON ref2.id = src.user_id
LEFT JOIN customer_club ref3 ON ref3.id = src.club_id
SET src.order_no = COALESCE(src.order_no, ref1.order_no),
    src.user_no = COALESCE(src.user_no, ref2.user_no),
    src.club_code = COALESCE(src.club_code, ref3.club_code),
    src.updated_at = src.updated_at
WHERE (src.order_no IS NULL AND ref1.order_no IS NOT NULL)
   OR (src.user_no IS NULL AND ref2.user_no IS NOT NULL)
   OR (src.club_code IS NULL AND ref3.club_code IS NOT NULL);

ALTER TABLE aftersale_request_item
    ADD COLUMN aftersale_no VARCHAR(32) NULL COMMENT '售后单号，逻辑关联 aftersale_request.aftersale_no' AFTER aftersale_id,
    ADD KEY idx_aftersale_request_item_aftersale_no (aftersale_no),
    ADD COLUMN shipment_no VARCHAR(32) NULL COMMENT '发货单号，逻辑关联 supply_shipment.shipment_no' AFTER shipment_id,
    ADD KEY idx_aftersale_request_item_shipment_no (shipment_no),
    ADD COLUMN sku_code VARCHAR(64) NULL COMMENT '规格编码，逻辑关联 catalog_sku.sku_code' AFTER sku_id,
    ADD KEY idx_aftersale_request_item_sku_code (sku_code);

UPDATE aftersale_request_item src
LEFT JOIN aftersale_request ref1 ON ref1.id = src.aftersale_id
LEFT JOIN supply_shipment ref2 ON ref2.id = src.shipment_id
LEFT JOIN catalog_sku ref3 ON ref3.id = src.sku_id
SET src.aftersale_no = COALESCE(src.aftersale_no, ref1.aftersale_no),
    src.shipment_no = COALESCE(src.shipment_no, ref2.shipment_no),
    src.sku_code = COALESCE(src.sku_code, ref3.sku_code),
    src.updated_at = src.updated_at
WHERE (src.aftersale_no IS NULL AND ref1.aftersale_no IS NOT NULL)
   OR (src.shipment_no IS NULL AND ref2.shipment_no IS NOT NULL)
   OR (src.sku_code IS NULL AND ref3.sku_code IS NOT NULL);

ALTER TABLE catalog_category
    ADD COLUMN parent_code VARCHAR(64) NULL COMMENT '上级品类编码，逻辑关联 catalog_category.code' AFTER parent_id,
    ADD KEY idx_catalog_category_parent_code (parent_code);

UPDATE catalog_category src
LEFT JOIN catalog_category ref1 ON ref1.id = src.parent_id
SET src.parent_code = COALESCE(src.parent_code, ref1.code),
    src.updated_at = src.updated_at
WHERE (src.parent_code IS NULL AND ref1.code IS NOT NULL);

UPDATE catalog_listing src
LEFT JOIN catalog_sku ref1 ON ref1.id = src.sku_id
LEFT JOIN catalog_spu ref2 ON ref2.id = src.spu_id
SET src.sku_code = COALESCE(src.sku_code, ref1.sku_code),
    src.product_code = COALESCE(src.product_code, ref2.code),
    src.updated_at = src.updated_at
WHERE (src.sku_code IS NULL AND ref1.sku_code IS NOT NULL)
   OR (src.product_code IS NULL AND ref2.code IS NOT NULL);

UPDATE catalog_listing_image src
LEFT JOIN catalog_listing ref1 ON ref1.id = src.listing_id
SET src.sale_product_no = COALESCE(src.sale_product_no, ref1.sale_product_no),
    src.updated_at = src.updated_at
WHERE (src.sale_product_no IS NULL AND ref1.sale_product_no IS NOT NULL);

ALTER TABLE catalog_product_attribute
    ADD COLUMN product_code VARCHAR(64) NULL COMMENT '商品编码，逻辑关联 catalog_spu.code' AFTER spu_id,
    ADD KEY idx_catalog_product_attribute_product_code (product_code);

UPDATE catalog_product_attribute src
LEFT JOIN catalog_spu ref1 ON ref1.id = src.spu_id
SET src.product_code = COALESCE(src.product_code, ref1.code),
    src.updated_at = src.updated_at
WHERE (src.product_code IS NULL AND ref1.code IS NOT NULL);

ALTER TABLE catalog_sku
    ADD COLUMN product_code VARCHAR(64) NULL COMMENT '商品编码，逻辑关联 catalog_spu.code' AFTER spu_id,
    ADD KEY idx_catalog_sku_product_code (product_code);

UPDATE catalog_sku src
LEFT JOIN catalog_spu ref1 ON ref1.id = src.spu_id
SET src.product_code = COALESCE(src.product_code, ref1.code),
    src.updated_at = src.updated_at
WHERE (src.product_code IS NULL AND ref1.code IS NOT NULL);

ALTER TABLE catalog_spu
    ADD COLUMN category_code VARCHAR(64) NULL COMMENT '品类编码，逻辑关联 catalog_category.code' AFTER category_id,
    ADD KEY idx_catalog_spu_category_code (category_code),
    ADD COLUMN supplier_code VARCHAR(64) NULL COMMENT '供应商编码，逻辑关联 supply_supplier.supplier_code' AFTER supplier_id,
    ADD KEY idx_catalog_spu_supplier_code (supplier_code);

UPDATE catalog_spu src
LEFT JOIN catalog_category ref1 ON ref1.id = src.category_id
LEFT JOIN supply_supplier ref2 ON ref2.id = src.supplier_id
SET src.category_code = COALESCE(src.category_code, ref1.code),
    src.supplier_code = COALESCE(src.supplier_code, ref2.supplier_code),
    src.updated_at = src.updated_at
WHERE (src.category_code IS NULL AND ref1.code IS NOT NULL)
   OR (src.supplier_code IS NULL AND ref2.supplier_code IS NOT NULL);

ALTER TABLE contract_order_agreement
    ADD COLUMN order_no VARCHAR(32) NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no' AFTER order_id,
    ADD UNIQUE KEY uk_contract_order_agreement_order_no (order_no),
    ADD COLUMN club_code VARCHAR(64) NULL COMMENT '俱乐部编码，逻辑关联 customer_club.club_code' AFTER club_id,
    ADD KEY idx_contract_order_agreement_club_code (club_code),
    ADD COLUMN template_code VARCHAR(64) NULL COMMENT '合同模板编码，逻辑关联 contract_template_version.template_code' AFTER template_version_id,
    ADD KEY idx_contract_order_agreement_template_code (template_code, template_version_no),
    ADD COLUMN template_version_no INT NULL COMMENT '签约模板版本序号，逻辑关联 contract_template_version.version_no' AFTER template_code,
    ADD COLUMN signer_user_no VARCHAR(32) NULL COMMENT '签署用户编号，逻辑关联 identity_user.user_no' AFTER signer_user_id,
    ADD KEY idx_contract_order_agreement_signer_user_no (signer_user_no);

UPDATE contract_order_agreement src
LEFT JOIN trade_order ref1 ON ref1.id = src.order_id
LEFT JOIN customer_club ref2 ON ref2.id = src.club_id
LEFT JOIN contract_template_version ref3 ON ref3.id = src.template_version_id
LEFT JOIN identity_user ref4 ON ref4.id = src.signer_user_id
SET src.order_no = COALESCE(src.order_no, ref1.order_no),
    src.club_code = COALESCE(src.club_code, ref2.club_code),
    src.template_code = COALESCE(src.template_code, ref3.template_code),
    src.template_version_no = COALESCE(src.template_version_no, ref3.version_no),
    src.signer_user_no = COALESCE(src.signer_user_no, ref4.user_no),
    src.updated_at = src.updated_at
WHERE (src.order_no IS NULL AND ref1.order_no IS NOT NULL)
   OR (src.club_code IS NULL AND ref2.club_code IS NOT NULL)
   OR (src.template_code IS NULL AND ref3.template_code IS NOT NULL)
   OR (src.template_version_no IS NULL AND ref3.version_no IS NOT NULL)
   OR (src.signer_user_no IS NULL AND ref4.user_no IS NOT NULL);

ALTER TABLE credit_account
    ADD COLUMN club_code VARCHAR(64) NULL COMMENT '俱乐部编码，逻辑关联 customer_club.club_code' AFTER club_id,
    ADD UNIQUE KEY uk_credit_account_club_code (club_code);

UPDATE credit_account src
LEFT JOIN customer_club ref1 ON ref1.id = src.club_id
SET src.club_code = COALESCE(src.club_code, ref1.club_code),
    src.updated_at = src.updated_at
WHERE (src.club_code IS NULL AND ref1.club_code IS NOT NULL);

ALTER TABLE credit_movement
    ADD COLUMN order_no VARCHAR(32) NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no' AFTER order_id,
    ADD KEY idx_credit_movement_order_no (order_no);

UPDATE credit_movement src
LEFT JOIN trade_order ref1 ON ref1.id = src.order_id
SET src.order_no = COALESCE(src.order_no, ref1.order_no),
    src.updated_at = src.updated_at
WHERE (src.order_no IS NULL AND ref1.order_no IS NOT NULL);

ALTER TABLE credit_repayment_reminder
    ADD COLUMN club_code VARCHAR(64) NULL COMMENT '俱乐部编码，逻辑关联 customer_club.club_code' AFTER club_id,
    ADD KEY idx_credit_repayment_reminder_club_code (club_code),
    ADD COLUMN order_no VARCHAR(32) NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no' AFTER order_id,
    ADD KEY idx_credit_repayment_reminder_order_no (order_no);

UPDATE credit_repayment_reminder src
LEFT JOIN customer_club ref1 ON ref1.id = src.club_id
LEFT JOIN trade_order ref2 ON ref2.id = src.order_id
SET src.club_code = COALESCE(src.club_code, ref1.club_code),
    src.order_no = COALESCE(src.order_no, ref2.order_no),
    src.updated_at = src.updated_at
WHERE (src.club_code IS NULL AND ref1.club_code IS NOT NULL)
   OR (src.order_no IS NULL AND ref2.order_no IS NOT NULL);

ALTER TABLE credit_reservation
    ADD COLUMN order_no VARCHAR(32) NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no' AFTER order_id,
    ADD UNIQUE KEY uk_credit_reservation_order_no (order_no);

UPDATE credit_reservation src
LEFT JOIN trade_order ref1 ON ref1.id = src.order_id
SET src.order_no = COALESCE(src.order_no, ref1.order_no),
    src.updated_at = src.updated_at
WHERE (src.order_no IS NULL AND ref1.order_no IS NOT NULL);

ALTER TABLE customer_club_order_access_grant
    ADD COLUMN order_no VARCHAR(32) NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no' AFTER order_id,
    ADD KEY idx_customer_club_order_access_grant_order_no (order_no);

UPDATE customer_club_order_access_grant src
LEFT JOIN trade_order ref1 ON ref1.id = src.order_id
SET src.order_no = COALESCE(src.order_no, ref1.order_no),
    src.updated_at = src.updated_at
WHERE (src.order_no IS NULL AND ref1.order_no IS NOT NULL);

ALTER TABLE finance_after_sale_adjustment
    ADD COLUMN aftersale_no VARCHAR(32) NULL COMMENT '售后单号，逻辑关联 aftersale_request.aftersale_no' AFTER aftersale_id,
    ADD KEY idx_finance_after_sale_adjustment_aftersale_no (aftersale_no),
    ADD COLUMN order_no VARCHAR(32) NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no' AFTER order_id,
    ADD KEY idx_finance_after_sale_adjustment_order_no (order_no),
    ADD COLUMN receivable_no VARCHAR(32) NULL COMMENT '应收单号，逻辑关联 finance_receivable.receivable_no' AFTER receivable_id,
    ADD KEY idx_finance_after_sale_adjustment_receivable_no (receivable_no),
    ADD COLUMN refund_no VARCHAR(32) NULL COMMENT '退款单号，逻辑关联 finance_refund_txn.refund_no' AFTER refund_txn_id,
    ADD KEY idx_finance_after_sale_adjustment_refund_no (refund_no);

UPDATE finance_after_sale_adjustment src
LEFT JOIN aftersale_request ref1 ON ref1.id = src.aftersale_id
LEFT JOIN trade_order ref2 ON ref2.id = src.order_id
LEFT JOIN finance_receivable ref3 ON ref3.id = src.receivable_id
LEFT JOIN finance_refund_txn ref4 ON ref4.id = src.refund_txn_id
SET src.aftersale_no = COALESCE(src.aftersale_no, ref1.aftersale_no),
    src.order_no = COALESCE(src.order_no, ref2.order_no),
    src.receivable_no = COALESCE(src.receivable_no, ref3.receivable_no),
    src.refund_no = COALESCE(src.refund_no, ref4.refund_no),
    src.updated_at = src.updated_at
WHERE (src.aftersale_no IS NULL AND ref1.aftersale_no IS NOT NULL)
   OR (src.order_no IS NULL AND ref2.order_no IS NOT NULL)
   OR (src.receivable_no IS NULL AND ref3.receivable_no IS NOT NULL)
   OR (src.refund_no IS NULL AND ref4.refund_no IS NOT NULL);

ALTER TABLE finance_invoice_document
    ADD COLUMN request_no VARCHAR(32) NULL COMMENT '开票申请单号，逻辑关联 finance_invoice_request.request_no' AFTER request_id,
    ADD KEY idx_finance_invoice_document_request_no (request_no),
    ADD COLUMN red_for_invoice_no VARCHAR(64) NULL COMMENT '被红冲的蓝字发票号，逻辑关联 finance_invoice_document.invoice_no' AFTER red_for_doc_id,
    ADD KEY idx_finance_invoice_document_red_for_invoice_no (red_for_invoice_no);

UPDATE finance_invoice_document src
LEFT JOIN finance_invoice_request ref1 ON ref1.id = src.request_id
LEFT JOIN finance_invoice_document ref2 ON ref2.id = src.red_for_doc_id
SET src.request_no = COALESCE(src.request_no, ref1.request_no),
    src.red_for_invoice_no = COALESCE(src.red_for_invoice_no, ref2.invoice_no),
    src.updated_at = src.updated_at
WHERE (src.request_no IS NULL AND ref1.request_no IS NOT NULL)
   OR (src.red_for_invoice_no IS NULL AND ref2.invoice_no IS NOT NULL);

ALTER TABLE finance_invoice_document_order
    ADD COLUMN invoice_no VARCHAR(64) NULL COMMENT '发票号码，逻辑关联 finance_invoice_document.invoice_no' AFTER document_id,
    ADD KEY idx_finance_invoice_document_order_invoice_no (invoice_no),
    ADD COLUMN order_no VARCHAR(32) NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no' AFTER order_id,
    ADD KEY idx_finance_invoice_document_order_order_no (order_no);

UPDATE finance_invoice_document_order src
LEFT JOIN finance_invoice_document ref1 ON ref1.id = src.document_id
LEFT JOIN trade_order ref2 ON ref2.id = src.order_id
SET src.invoice_no = COALESCE(src.invoice_no, ref1.invoice_no),
    src.order_no = COALESCE(src.order_no, ref2.order_no),
    src.updated_at = src.updated_at
WHERE (src.invoice_no IS NULL AND ref1.invoice_no IS NOT NULL)
   OR (src.order_no IS NULL AND ref2.order_no IS NOT NULL);

ALTER TABLE finance_invoice_file_version
    ADD COLUMN invoice_no VARCHAR(64) NULL COMMENT '发票号码，逻辑关联 finance_invoice_document.invoice_no' AFTER document_id,
    ADD KEY idx_finance_invoice_file_version_invoice_no (invoice_no);

UPDATE finance_invoice_file_version src
LEFT JOIN finance_invoice_document ref1 ON ref1.id = src.document_id
SET src.invoice_no = COALESCE(src.invoice_no, ref1.invoice_no),
    src.updated_at = src.updated_at
WHERE (src.invoice_no IS NULL AND ref1.invoice_no IS NOT NULL);

ALTER TABLE finance_invoice_order
    ADD COLUMN request_no VARCHAR(32) NULL COMMENT '开票申请单号，逻辑关联 finance_invoice_request.request_no' AFTER request_id,
    ADD KEY idx_finance_invoice_order_request_no (request_no),
    ADD COLUMN order_no VARCHAR(32) NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no' AFTER order_id,
    ADD KEY idx_finance_invoice_order_order_no (order_no);

UPDATE finance_invoice_order src
LEFT JOIN finance_invoice_request ref1 ON ref1.id = src.request_id
LEFT JOIN trade_order ref2 ON ref2.id = src.order_id
SET src.request_no = COALESCE(src.request_no, ref1.request_no),
    src.order_no = COALESCE(src.order_no, ref2.order_no),
    src.updated_at = src.updated_at
WHERE (src.request_no IS NULL AND ref1.request_no IS NOT NULL)
   OR (src.order_no IS NULL AND ref2.order_no IS NOT NULL);

ALTER TABLE finance_invoice_request
    ADD COLUMN user_no VARCHAR(32) NULL COMMENT '用户编号，逻辑关联 identity_user.user_no' AFTER user_id,
    ADD KEY idx_finance_invoice_request_user_no (user_no),
    ADD COLUMN club_code VARCHAR(64) NULL COMMENT '俱乐部编码，逻辑关联 customer_club.club_code' AFTER club_id,
    ADD KEY idx_finance_invoice_request_club_code (club_code);

UPDATE finance_invoice_request src
LEFT JOIN identity_user ref1 ON ref1.id = src.user_id
LEFT JOIN customer_club ref2 ON ref2.id = src.club_id
SET src.user_no = COALESCE(src.user_no, ref1.user_no),
    src.club_code = COALESCE(src.club_code, ref2.club_code),
    src.updated_at = src.updated_at
WHERE (src.user_no IS NULL AND ref1.user_no IS NOT NULL)
   OR (src.club_code IS NULL AND ref2.club_code IS NOT NULL);

ALTER TABLE finance_invoice_request_event
    ADD COLUMN request_no VARCHAR(32) NULL COMMENT '开票申请单号，逻辑关联 finance_invoice_request.request_no' AFTER request_id,
    ADD KEY idx_finance_invoice_request_event_request_no (request_no);

UPDATE finance_invoice_request_event src
LEFT JOIN finance_invoice_request ref1 ON ref1.id = src.request_id
SET src.request_no = COALESCE(src.request_no, ref1.request_no),
    src.updated_at = src.updated_at
WHERE (src.request_no IS NULL AND ref1.request_no IS NOT NULL);

ALTER TABLE finance_payment_txn
    ADD COLUMN order_no VARCHAR(32) NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no' AFTER order_id,
    ADD KEY idx_finance_payment_txn_order_no (order_no, price_version_no),
    ADD COLUMN price_version_no INT NULL COMMENT '支付绑定的同单报价序号，逻辑关联 trade_order_price_version.version_no' AFTER price_version_id;

UPDATE finance_payment_txn src
LEFT JOIN trade_order ref1 ON ref1.id = src.order_id
LEFT JOIN trade_order_price_version ref2 ON ref2.id = src.price_version_id AND ref2.order_id = src.order_id
SET src.order_no = COALESCE(src.order_no, ref1.order_no),
    src.price_version_no = COALESCE(src.price_version_no, ref2.version_no),
    src.updated_at = src.updated_at
WHERE (src.order_no IS NULL AND ref1.order_no IS NOT NULL)
   OR (src.price_version_no IS NULL AND ref2.version_no IS NOT NULL);

ALTER TABLE finance_receipt
    ADD COLUMN club_code VARCHAR(64) NULL COMMENT '俱乐部编码，逻辑关联 customer_club.club_code' AFTER club_id,
    ADD KEY idx_finance_receipt_club_code (club_code);

UPDATE finance_receipt src
LEFT JOIN customer_club ref1 ON ref1.id = src.club_id
SET src.club_code = COALESCE(src.club_code, ref1.club_code),
    src.updated_at = src.updated_at
WHERE (src.club_code IS NULL AND ref1.club_code IS NOT NULL);

ALTER TABLE finance_receipt_allocation
    ADD COLUMN receipt_no VARCHAR(32) NULL COMMENT '收款单号，逻辑关联 finance_receipt.receipt_no' AFTER receipt_id,
    ADD KEY idx_finance_receipt_allocation_receipt_no (receipt_no),
    ADD COLUMN receivable_no VARCHAR(32) NULL COMMENT '应收单号，逻辑关联 finance_receivable.receivable_no' AFTER receivable_id,
    ADD KEY idx_finance_receipt_allocation_receivable_no (receivable_no);

UPDATE finance_receipt_allocation src
LEFT JOIN finance_receipt ref1 ON ref1.id = src.receipt_id
LEFT JOIN finance_receivable ref2 ON ref2.id = src.receivable_id
SET src.receipt_no = COALESCE(src.receipt_no, ref1.receipt_no),
    src.receivable_no = COALESCE(src.receivable_no, ref2.receivable_no),
    src.updated_at = src.updated_at
WHERE (src.receipt_no IS NULL AND ref1.receipt_no IS NOT NULL)
   OR (src.receivable_no IS NULL AND ref2.receivable_no IS NOT NULL);

ALTER TABLE finance_receipt_attachment
    ADD COLUMN receipt_no VARCHAR(32) NULL COMMENT '收款单号，逻辑关联 finance_receipt.receipt_no' AFTER receipt_id,
    ADD KEY idx_finance_receipt_attachment_receipt_no (receipt_no);

UPDATE finance_receipt_attachment src
LEFT JOIN finance_receipt ref1 ON ref1.id = src.receipt_id
SET src.receipt_no = COALESCE(src.receipt_no, ref1.receipt_no),
    src.updated_at = src.updated_at
WHERE (src.receipt_no IS NULL AND ref1.receipt_no IS NOT NULL);

ALTER TABLE finance_receivable
    ADD COLUMN order_no VARCHAR(32) NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no' AFTER order_id,
    ADD UNIQUE KEY uk_finance_receivable_order_no (order_no),
    ADD COLUMN club_code VARCHAR(64) NULL COMMENT '俱乐部编码，逻辑关联 customer_club.club_code' AFTER club_id,
    ADD KEY idx_finance_receivable_club_code (club_code);

UPDATE finance_receivable src
LEFT JOIN trade_order ref1 ON ref1.id = src.order_id
LEFT JOIN customer_club ref2 ON ref2.id = src.club_id
SET src.order_no = COALESCE(src.order_no, ref1.order_no),
    src.club_code = COALESCE(src.club_code, ref2.club_code),
    src.updated_at = src.updated_at
WHERE (src.order_no IS NULL AND ref1.order_no IS NOT NULL)
   OR (src.club_code IS NULL AND ref2.club_code IS NOT NULL);

ALTER TABLE finance_receivable_part
    ADD COLUMN receivable_no VARCHAR(32) NULL COMMENT '应收单号，逻辑关联 finance_receivable.receivable_no' AFTER receivable_id,
    ADD KEY idx_finance_receivable_part_receivable_no (receivable_no);

UPDATE finance_receivable_part src
LEFT JOIN finance_receivable ref1 ON ref1.id = src.receivable_id
SET src.receivable_no = COALESCE(src.receivable_no, ref1.receivable_no),
    src.updated_at = src.updated_at
WHERE (src.receivable_no IS NULL AND ref1.receivable_no IS NOT NULL);

ALTER TABLE finance_refund_txn
    ADD COLUMN payment_txn_no VARCHAR(32) NULL COMMENT '商户支付流水号，逻辑关联 finance_payment_txn.txn_no' AFTER payment_txn_id,
    ADD KEY idx_finance_refund_txn_payment_txn_no (payment_txn_no),
    ADD COLUMN order_no VARCHAR(32) NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no' AFTER order_id,
    ADD KEY idx_finance_refund_txn_order_no (order_no),
    ADD COLUMN aftersale_no VARCHAR(32) NULL COMMENT '售后单号，逻辑关联 aftersale_request.aftersale_no' AFTER aftersale_id,
    ADD KEY idx_finance_refund_txn_aftersale_no (aftersale_no);

UPDATE finance_refund_txn src
LEFT JOIN finance_payment_txn ref1 ON ref1.id = src.payment_txn_id
LEFT JOIN trade_order ref2 ON ref2.id = src.order_id
LEFT JOIN aftersale_request ref3 ON ref3.id = src.aftersale_id
SET src.payment_txn_no = COALESCE(src.payment_txn_no, ref1.txn_no),
    src.order_no = COALESCE(src.order_no, ref2.order_no),
    src.aftersale_no = COALESCE(src.aftersale_no, ref3.aftersale_no),
    src.updated_at = src.updated_at
WHERE (src.payment_txn_no IS NULL AND ref1.txn_no IS NOT NULL)
   OR (src.order_no IS NULL AND ref2.order_no IS NOT NULL)
   OR (src.aftersale_no IS NULL AND ref3.aftersale_no IS NOT NULL);

ALTER TABLE finance_supplier_invoice
    ADD COLUMN payable_no VARCHAR(32) NULL COMMENT '应付单号，逻辑关联 finance_supplier_payable.payable_no' AFTER payable_id,
    ADD KEY idx_finance_supplier_invoice_payable_no (payable_no),
    ADD COLUMN supplier_code VARCHAR(64) NULL COMMENT '供应商编码，逻辑关联 supply_supplier.supplier_code' AFTER supplier_id,
    ADD KEY idx_finance_supplier_invoice_supplier_code (supplier_code);

UPDATE finance_supplier_invoice src
LEFT JOIN finance_supplier_payable ref1 ON ref1.id = src.payable_id
LEFT JOIN supply_supplier ref2 ON ref2.id = src.supplier_id
SET src.payable_no = COALESCE(src.payable_no, ref1.payable_no),
    src.supplier_code = COALESCE(src.supplier_code, ref2.supplier_code),
    src.updated_at = src.updated_at
WHERE (src.payable_no IS NULL AND ref1.payable_no IS NOT NULL)
   OR (src.supplier_code IS NULL AND ref2.supplier_code IS NOT NULL);

ALTER TABLE finance_supplier_payable
    ADD COLUMN supplier_code VARCHAR(64) NULL COMMENT '供应商编码，逻辑关联 supply_supplier.supplier_code' AFTER supplier_id,
    ADD KEY idx_finance_supplier_payable_supplier_code (supplier_code),
    ADD COLUMN purchase_receipt_no VARCHAR(32) NULL COMMENT '采购验收单号，逻辑关联 supply_purchase_receipt.receipt_no' AFTER purchase_receipt_id,
    ADD KEY idx_finance_supplier_payable_purchase_receipt_no (purchase_receipt_no);

UPDATE finance_supplier_payable src
LEFT JOIN supply_supplier ref1 ON ref1.id = src.supplier_id
LEFT JOIN supply_purchase_receipt ref2 ON ref2.id = src.purchase_receipt_id
SET src.supplier_code = COALESCE(src.supplier_code, ref1.supplier_code),
    src.purchase_receipt_no = COALESCE(src.purchase_receipt_no, ref2.receipt_no),
    src.updated_at = src.updated_at
WHERE (src.supplier_code IS NULL AND ref1.supplier_code IS NOT NULL)
   OR (src.purchase_receipt_no IS NULL AND ref2.receipt_no IS NOT NULL);

ALTER TABLE finance_supplier_payment
    ADD COLUMN payable_no VARCHAR(32) NULL COMMENT '应付单号，逻辑关联 finance_supplier_payable.payable_no' AFTER payable_id,
    ADD KEY idx_finance_supplier_payment_payable_no (payable_no),
    ADD COLUMN supplier_code VARCHAR(64) NULL COMMENT '供应商编码，逻辑关联 supply_supplier.supplier_code' AFTER supplier_id,
    ADD KEY idx_finance_supplier_payment_supplier_code (supplier_code);

UPDATE finance_supplier_payment src
LEFT JOIN finance_supplier_payable ref1 ON ref1.id = src.payable_id
LEFT JOIN supply_supplier ref2 ON ref2.id = src.supplier_id
SET src.payable_no = COALESCE(src.payable_no, ref1.payable_no),
    src.supplier_code = COALESCE(src.supplier_code, ref2.supplier_code),
    src.updated_at = src.updated_at
WHERE (src.payable_no IS NULL AND ref1.payable_no IS NOT NULL)
   OR (src.supplier_code IS NULL AND ref2.supplier_code IS NOT NULL);

ALTER TABLE finance_supplier_payment_voucher
    ADD COLUMN payment_no VARCHAR(32) NULL COMMENT '供应商付款单号，逻辑关联 finance_supplier_payment.payment_no' AFTER payment_id,
    ADD KEY idx_finance_supplier_payment_voucher_payment_no (payment_no);

UPDATE finance_supplier_payment_voucher src
LEFT JOIN finance_supplier_payment ref1 ON ref1.id = src.payment_id
SET src.payment_no = COALESCE(src.payment_no, ref1.payment_no),
    src.updated_at = src.updated_at
WHERE (src.payment_no IS NULL AND ref1.payment_no IS NOT NULL);

ALTER TABLE operations_hot_recommendation
    ADD COLUMN sale_product_no VARCHAR(40) NULL COMMENT '在售商品编号，逻辑关联 catalog_listing.sale_product_no' AFTER listing_id,
    ADD KEY idx_operations_hot_recommendation_sale_product_no (sale_product_no);

UPDATE operations_hot_recommendation src
LEFT JOIN catalog_listing ref1 ON ref1.id = src.listing_id
SET src.sale_product_no = COALESCE(src.sale_product_no, ref1.sale_product_no),
    src.updated_at = src.updated_at
WHERE (src.sale_product_no IS NULL AND ref1.sale_product_no IS NOT NULL);

ALTER TABLE operations_user_browse_event
    ADD COLUMN sale_product_no VARCHAR(40) NULL COMMENT '在售商品编号，逻辑关联 catalog_listing.sale_product_no' AFTER listing_id,
    ADD KEY idx_operations_user_browse_event_sale_product_no (sale_product_no);

UPDATE operations_user_browse_event src
LEFT JOIN catalog_listing ref1 ON ref1.id = src.listing_id
SET src.sale_product_no = COALESCE(src.sale_product_no, ref1.sale_product_no),
    src.updated_at = src.updated_at
WHERE (src.sale_product_no IS NULL AND ref1.sale_product_no IS NOT NULL);

ALTER TABLE supply_delivery_exception
    ADD COLUMN order_no VARCHAR(32) NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no' AFTER order_id,
    ADD KEY idx_supply_delivery_exception_order_no (order_no);

UPDATE supply_delivery_exception src
LEFT JOIN trade_order ref1 ON ref1.id = src.order_id
SET src.order_no = COALESCE(src.order_no, ref1.order_no),
    src.updated_at = src.updated_at
WHERE (src.order_no IS NULL AND ref1.order_no IS NOT NULL);

ALTER TABLE supply_fulfillment_task
    ADD COLUMN order_no VARCHAR(32) NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no' AFTER order_id,
    ADD KEY idx_supply_fulfillment_task_order_no (order_no);

UPDATE supply_fulfillment_task src
LEFT JOIN trade_order ref1 ON ref1.id = src.order_id
SET src.order_no = COALESCE(src.order_no, ref1.order_no),
    src.updated_at = src.updated_at
WHERE (src.order_no IS NULL AND ref1.order_no IS NOT NULL);

ALTER TABLE supply_order_gift_movement
    ADD COLUMN order_no VARCHAR(32) NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no' AFTER order_id,
    ADD KEY idx_supply_order_gift_movement_order_no (order_no),
    ADD COLUMN aftersale_no VARCHAR(32) NULL COMMENT '售后单号，逻辑关联 aftersale_request.aftersale_no' AFTER aftersale_id,
    ADD KEY idx_supply_order_gift_movement_aftersale_no (aftersale_no),
    ADD COLUMN sku_code VARCHAR(64) NULL COMMENT '赠品规格编码，逻辑关联 catalog_sku.sku_code' AFTER gift_sku_id,
    ADD KEY idx_supply_order_gift_movement_sku_code (sku_code);

UPDATE supply_order_gift_movement src
LEFT JOIN trade_order ref1 ON ref1.id = src.order_id
LEFT JOIN aftersale_request ref2 ON ref2.id = src.aftersale_id
LEFT JOIN catalog_sku ref3 ON ref3.id = src.gift_sku_id
SET src.order_no = COALESCE(src.order_no, ref1.order_no),
    src.aftersale_no = COALESCE(src.aftersale_no, ref2.aftersale_no),
    src.sku_code = COALESCE(src.sku_code, ref3.sku_code),
    src.updated_at = src.updated_at
WHERE (src.order_no IS NULL AND ref1.order_no IS NOT NULL)
   OR (src.aftersale_no IS NULL AND ref2.aftersale_no IS NOT NULL)
   OR (src.sku_code IS NULL AND ref3.sku_code IS NOT NULL);

ALTER TABLE supply_shipment
    ADD COLUMN order_no VARCHAR(32) NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no' AFTER order_id,
    ADD KEY idx_supply_shipment_order_no (order_no);

UPDATE supply_shipment src
LEFT JOIN trade_order ref1 ON ref1.id = src.order_id
SET src.order_no = COALESCE(src.order_no, ref1.order_no),
    src.updated_at = src.updated_at
WHERE (src.order_no IS NULL AND ref1.order_no IS NOT NULL);

ALTER TABLE support_ticket
    ADD COLUMN order_no VARCHAR(32) NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no' AFTER order_id,
    ADD KEY idx_support_ticket_order_no (order_no);

UPDATE support_ticket src
LEFT JOIN trade_order ref1 ON ref1.id = src.order_id
SET src.order_no = COALESCE(src.order_no, ref1.order_no),
    src.updated_at = src.updated_at
WHERE (src.order_no IS NULL AND ref1.order_no IS NOT NULL);

ALTER TABLE trade_cart_item
    ADD COLUMN user_no VARCHAR(32) NULL COMMENT '用户编号，逻辑关联 identity_user.user_no' AFTER user_id,
    ADD KEY idx_trade_cart_item_user_no (user_no, club_code, sku_code),
    ADD COLUMN club_code VARCHAR(64) NULL COMMENT '俱乐部编码，逻辑关联 customer_club.club_code' AFTER club_id,
    ADD KEY idx_trade_cart_item_club_code (club_code),
    ADD COLUMN sale_product_no VARCHAR(40) NULL COMMENT '在售商品编号，逻辑关联 catalog_listing.sale_product_no' AFTER listing_id,
    ADD KEY idx_trade_cart_item_sale_product_no (sale_product_no),
    ADD COLUMN sku_code VARCHAR(64) NULL COMMENT '规格编码，逻辑关联 catalog_sku.sku_code' AFTER sku_id,
    ADD KEY idx_trade_cart_item_sku_code (sku_code);

UPDATE trade_cart_item src
LEFT JOIN identity_user ref1 ON ref1.id = src.user_id
LEFT JOIN customer_club ref2 ON ref2.id = src.club_id
LEFT JOIN catalog_listing ref3 ON ref3.id = src.listing_id
LEFT JOIN catalog_sku ref4 ON ref4.id = src.sku_id
SET src.user_no = COALESCE(src.user_no, ref1.user_no),
    src.club_code = COALESCE(src.club_code, ref2.club_code),
    src.sale_product_no = COALESCE(src.sale_product_no, ref3.sale_product_no),
    src.sku_code = COALESCE(src.sku_code, ref4.sku_code),
    src.updated_at = src.updated_at
WHERE (src.user_no IS NULL AND ref1.user_no IS NOT NULL)
   OR (src.club_code IS NULL AND ref2.club_code IS NOT NULL)
   OR (src.sale_product_no IS NULL AND ref3.sale_product_no IS NOT NULL)
   OR (src.sku_code IS NULL AND ref4.sku_code IS NOT NULL);

ALTER TABLE trade_club_order_verification
    ADD COLUMN order_no VARCHAR(32) NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no' AFTER order_id,
    ADD KEY idx_trade_club_order_verification_order_no (order_no),
    ADD COLUMN club_code VARCHAR(64) NULL COMMENT '俱乐部编码，逻辑关联 customer_club.club_code' AFTER club_id,
    ADD KEY idx_trade_club_order_verification_club_code (club_code),
    ADD COLUMN buyer_no VARCHAR(32) NULL COMMENT '下单用户编号，逻辑关联 identity_user.user_no' AFTER buyer_id,
    ADD KEY idx_trade_club_order_verification_buyer_no (buyer_no);

UPDATE trade_club_order_verification src
LEFT JOIN trade_order ref1 ON ref1.id = src.order_id
LEFT JOIN customer_club ref2 ON ref2.id = src.club_id
LEFT JOIN identity_user ref3 ON ref3.id = src.buyer_id
SET src.order_no = COALESCE(src.order_no, ref1.order_no),
    src.club_code = COALESCE(src.club_code, ref2.club_code),
    src.buyer_no = COALESCE(src.buyer_no, ref3.user_no),
    src.updated_at = src.updated_at
WHERE (src.order_no IS NULL AND ref1.order_no IS NOT NULL)
   OR (src.club_code IS NULL AND ref2.club_code IS NOT NULL)
   OR (src.buyer_no IS NULL AND ref3.user_no IS NOT NULL);

ALTER TABLE trade_delivery_acceptance
    ADD COLUMN order_no VARCHAR(32) NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no' AFTER order_id,
    ADD KEY idx_trade_delivery_acceptance_order_no (order_no),
    ADD COLUMN shipment_no VARCHAR(32) NULL COMMENT '发货单号，逻辑关联 supply_shipment.shipment_no' AFTER shipment_id,
    ADD UNIQUE KEY uk_trade_delivery_acceptance_shipment_no (shipment_no);

UPDATE trade_delivery_acceptance src
LEFT JOIN trade_order ref1 ON ref1.id = src.order_id
LEFT JOIN supply_shipment ref2 ON ref2.id = src.shipment_id
SET src.order_no = COALESCE(src.order_no, ref1.order_no),
    src.shipment_no = COALESCE(src.shipment_no, ref2.shipment_no),
    src.updated_at = src.updated_at
WHERE (src.order_no IS NULL AND ref1.order_no IS NOT NULL)
   OR (src.shipment_no IS NULL AND ref2.shipment_no IS NOT NULL);

ALTER TABLE trade_order
    ADD COLUMN user_no VARCHAR(32) NULL COMMENT '用户编号，逻辑关联 identity_user.user_no' AFTER user_id,
    ADD KEY idx_trade_order_user_no (user_no, created_at),
    ADD COLUMN club_code VARCHAR(64) NULL COMMENT '俱乐部编码，逻辑关联 customer_club.club_code' AFTER club_id,
    ADD KEY idx_trade_order_club_code (club_code, created_at),
    ADD COLUMN policy_version VARCHAR(32) NULL COMMENT '成交交易策略版本，逻辑关联 trade_policy_version.policy_version' AFTER policy_version_id,
    ADD KEY idx_trade_order_policy_version (policy_version),
    ADD COLUMN current_price_version_no INT NULL COMMENT '当前同单报价序号，逻辑关联 trade_order_price_version.version_no' AFTER current_price_version_id;

UPDATE trade_order src
LEFT JOIN identity_user ref1 ON ref1.id = src.user_id
LEFT JOIN customer_club ref2 ON ref2.id = src.club_id
LEFT JOIN trade_policy_version ref3 ON ref3.id = src.policy_version_id
LEFT JOIN trade_order_price_version ref4 ON ref4.id = src.current_price_version_id AND ref4.order_id = src.id
SET src.user_no = COALESCE(src.user_no, ref1.user_no),
    src.club_code = COALESCE(src.club_code, ref2.club_code),
    src.policy_version = COALESCE(src.policy_version, ref3.policy_version),
    src.current_price_version_no = COALESCE(src.current_price_version_no, ref4.version_no),
    src.updated_at = src.updated_at
WHERE (src.user_no IS NULL AND ref1.user_no IS NOT NULL)
   OR (src.club_code IS NULL AND ref2.club_code IS NOT NULL)
   OR (src.policy_version IS NULL AND ref3.policy_version IS NOT NULL)
   OR (src.current_price_version_no IS NULL AND ref4.version_no IS NOT NULL);

ALTER TABLE trade_order_address_snapshot
    ADD COLUMN order_no VARCHAR(32) NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no' AFTER order_id,
    ADD UNIQUE KEY uk_trade_order_address_snapshot_order_no (order_no);

UPDATE trade_order_address_snapshot src
LEFT JOIN trade_order ref1 ON ref1.id = src.order_id
SET src.order_no = COALESCE(src.order_no, ref1.order_no),
    src.updated_at = src.updated_at
WHERE (src.order_no IS NULL AND ref1.order_no IS NOT NULL);

ALTER TABLE trade_order_gift
    ADD COLUMN order_no VARCHAR(32) NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no' AFTER order_id,
    ADD KEY idx_trade_order_gift_order_no (order_no);

UPDATE trade_order_gift src
LEFT JOIN trade_order ref1 ON ref1.id = src.order_id
LEFT JOIN catalog_promo_gift_rule ref2 ON ref2.id = src.promo_rule_id
LEFT JOIN catalog_sku ref3 ON ref3.id = src.gift_sku_id
SET src.order_no = COALESCE(src.order_no, ref1.order_no),
    src.rule_no = COALESCE(src.rule_no, ref2.rule_no),
    src.sku_code = COALESCE(src.sku_code, ref3.sku_code),
    src.updated_at = src.updated_at
WHERE (src.order_no IS NULL AND ref1.order_no IS NOT NULL)
   OR (src.rule_no IS NULL AND ref2.rule_no IS NOT NULL)
   OR (src.sku_code IS NULL AND ref3.sku_code IS NOT NULL);

ALTER TABLE trade_order_item
    ADD COLUMN order_no VARCHAR(32) NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no' AFTER order_id,
    ADD KEY idx_trade_order_item_order_no (order_no),
    ADD KEY idx_trade_order_item_sku_order (sku_code, order_no);

UPDATE trade_order_item src
LEFT JOIN trade_order ref1 ON ref1.id = src.order_id
LEFT JOIN catalog_listing ref2 ON ref2.id = src.listing_id
LEFT JOIN catalog_spu ref3 ON ref3.id = src.spu_id
LEFT JOIN catalog_sku ref4 ON ref4.id = src.sku_id
SET src.order_no = COALESCE(src.order_no, ref1.order_no),
    src.sale_product_no = COALESCE(src.sale_product_no, ref2.sale_product_no),
    src.product_code = COALESCE(src.product_code, ref3.code),
    src.sku_code = COALESCE(src.sku_code, ref4.sku_code),
    src.updated_at = src.updated_at
WHERE (src.order_no IS NULL AND ref1.order_no IS NOT NULL)
   OR (src.sale_product_no IS NULL AND ref2.sale_product_no IS NOT NULL)
   OR (src.product_code IS NULL AND ref3.code IS NOT NULL)
   OR (src.sku_code IS NULL AND ref4.sku_code IS NOT NULL);

ALTER TABLE trade_order_price_version
    ADD COLUMN order_no VARCHAR(32) NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no' AFTER order_id,
    ADD UNIQUE KEY uk_trade_order_price_version_order_no (order_no, version_no),
    ADD COLUMN sales_rule_code VARCHAR(64) NULL COMMENT '调价规则编码，逻辑关联 catalog_cash_discount_rule.rule_code' AFTER sales_rule_id,
    ADD KEY idx_trade_order_price_version_sales_rule_code (sales_rule_code);

UPDATE trade_order_price_version src
LEFT JOIN trade_order ref1 ON ref1.id = src.order_id
LEFT JOIN catalog_cash_discount_rule ref2 ON ref2.id = src.sales_rule_id
SET src.order_no = COALESCE(src.order_no, ref1.order_no),
    src.sales_rule_code = COALESCE(src.sales_rule_code, ref2.rule_code),
    src.updated_at = src.updated_at
WHERE (src.order_no IS NULL AND ref1.order_no IS NOT NULL)
   OR (src.sales_rule_code IS NULL AND ref2.rule_code IS NOT NULL);

ALTER TABLE trade_order_status_log
    ADD COLUMN order_no VARCHAR(32) NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no' AFTER order_id,
    ADD KEY idx_trade_order_status_log_order_no (order_no);

UPDATE trade_order_status_log src
LEFT JOIN trade_order ref1 ON ref1.id = src.order_id
SET src.order_no = COALESCE(src.order_no, ref1.order_no),
    src.updated_at = src.updated_at
WHERE (src.order_no IS NULL AND ref1.order_no IS NOT NULL);

-- 同事务保存建单去重凭据，成功结果由订单及首版报价还原，避免保存整份请求或响应。
CREATE TABLE trade_order_submission (
    id BIGINT UNSIGNED NOT NULL COMMENT '提交记录主键',
    order_no VARCHAR(32) NOT NULL COMMENT '成功创建的订单号，逻辑关联 trade_order.order_no',
    request_key VARCHAR(64) NOT NULL COMMENT '按买家隔离的提交键摘要',
    request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '规范化下单内容摘要，用于识别同键异参',
    quote_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '已消费的预结算令牌摘要，避免换键重复下单',
    original_deadline DATETIME(6) NULL COMMENT '首次提交的付款期限（UTC），重试按原值返回',
    version BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    created_by BIGINT UNSIGNED NULL COMMENT '创建人员工ID，小程序操作为空',
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间（UTC）',
    updated_by BIGINT UNSIGNED NULL COMMENT '更新人员工ID',
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC）',
    deleted TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除',
    PRIMARY KEY (id),
    UNIQUE KEY uk_submission_order_no (order_no),
    UNIQUE KEY uk_submission_request_key (request_key),
    UNIQUE KEY uk_submission_quote_hash (quote_hash)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='下单去重技术记录，与业务订单分开保存';

INSERT INTO trade_order_submission (id, order_no, request_key, request_hash, quote_hash, original_deadline, created_at, updated_at)
SELECT id, order_no, idempotency_key, create_request_hash, checkout_token_hash, create_pay_expire_at, created_at, created_at
FROM trade_order
WHERE idempotency_key IS NOT NULL AND create_request_hash IS NOT NULL AND checkout_token_hash IS NOT NULL;
