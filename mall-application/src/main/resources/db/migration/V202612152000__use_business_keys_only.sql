-- 在售、订单与财务每项业务关联只存一份稳定编号。上线前停止旧版写入，先校验整批，再回填和收紧。
-- 旧关联不存在、编号不一致或版本串单时，本次迁移在改动业务表之前终止。
-- 订单行、额度账户、操作员工等没有唯一业务编号的实体继续用主键定位。
CREATE TEMPORARY TABLE mall_link_check (
    source_table VARCHAR(64) PRIMARY KEY,
    invalid_count BIGINT NOT NULL,
    CONSTRAINT chk_mall_business_links CHECK (invalid_count = 0)
);

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'aftersale_event', COUNT(*) FROM aftersale_event s
LEFT JOIN aftersale_request r1 ON r1.id = s.aftersale_id
WHERE (s.aftersale_id IS NOT NULL AND (r1.aftersale_no IS NULL OR TRIM(r1.aftersale_no) = '' OR (s.aftersale_no IS NOT NULL AND CAST(s.aftersale_no AS BINARY) <> CAST(r1.aftersale_no AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'aftersale_evidence', COUNT(*) FROM aftersale_evidence s
LEFT JOIN aftersale_request r1 ON r1.id = s.aftersale_id
WHERE (s.aftersale_id IS NOT NULL AND (r1.aftersale_no IS NULL OR TRIM(r1.aftersale_no) = '' OR (s.aftersale_no IS NOT NULL AND CAST(s.aftersale_no AS BINARY) <> CAST(r1.aftersale_no AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'aftersale_request', COUNT(*) FROM aftersale_request s
LEFT JOIN trade_order r1 ON r1.id = s.order_id
LEFT JOIN identity_user r2 ON r2.id = s.user_id
LEFT JOIN customer_club r3 ON r3.id = s.club_id
WHERE (s.order_id IS NOT NULL AND (r1.order_no IS NULL OR TRIM(r1.order_no) = '' OR (s.order_no IS NOT NULL AND CAST(s.order_no AS BINARY) <> CAST(r1.order_no AS BINARY))))
   OR (s.user_id IS NOT NULL AND (r2.user_no IS NULL OR TRIM(r2.user_no) = '' OR (s.user_no IS NOT NULL AND CAST(s.user_no AS BINARY) <> CAST(r2.user_no AS BINARY))))
   OR (s.club_id IS NOT NULL AND (r3.club_code IS NULL OR TRIM(r3.club_code) = '' OR (s.club_code IS NOT NULL AND CAST(s.club_code AS BINARY) <> CAST(r3.club_code AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'aftersale_request_item', COUNT(*) FROM aftersale_request_item s
LEFT JOIN aftersale_request r1 ON r1.id = s.aftersale_id
LEFT JOIN supply_shipment r2 ON r2.id = s.shipment_id
LEFT JOIN catalog_sku r3 ON r3.id = s.sku_id
WHERE (s.aftersale_id IS NOT NULL AND (r1.aftersale_no IS NULL OR TRIM(r1.aftersale_no) = '' OR (s.aftersale_no IS NOT NULL AND CAST(s.aftersale_no AS BINARY) <> CAST(r1.aftersale_no AS BINARY))))
   OR (s.shipment_id IS NOT NULL AND (r2.shipment_no IS NULL OR TRIM(r2.shipment_no) = '' OR (s.shipment_no IS NOT NULL AND CAST(s.shipment_no AS BINARY) <> CAST(r2.shipment_no AS BINARY))))
   OR (s.sku_id IS NOT NULL AND (r3.sku_code IS NULL OR TRIM(r3.sku_code) = '' OR (s.sku_code IS NOT NULL AND CAST(s.sku_code AS BINARY) <> CAST(r3.sku_code AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'catalog_category', COUNT(*) FROM catalog_category s
LEFT JOIN catalog_category r1 ON r1.id = s.parent_id
WHERE (s.parent_id IS NOT NULL AND (r1.code IS NULL OR TRIM(r1.code) = '' OR (s.parent_code IS NOT NULL AND CAST(s.parent_code AS BINARY) <> CAST(r1.code AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'catalog_listing', COUNT(*) FROM catalog_listing s
LEFT JOIN catalog_sku r1 ON r1.id = s.sku_id
LEFT JOIN catalog_spu r2 ON r2.id = s.spu_id
WHERE (s.sku_id IS NOT NULL AND (r1.sku_code IS NULL OR TRIM(r1.sku_code) = '' OR (s.sku_code IS NOT NULL AND CAST(s.sku_code AS BINARY) <> CAST(r1.sku_code AS BINARY))))
   OR (s.spu_id IS NOT NULL AND (r2.code IS NULL OR TRIM(r2.code) = '' OR (s.product_code IS NOT NULL AND CAST(s.product_code AS BINARY) <> CAST(r2.code AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'catalog_listing_image', COUNT(*) FROM catalog_listing_image s
LEFT JOIN catalog_listing r1 ON r1.id = s.listing_id
WHERE (s.listing_id IS NOT NULL AND (r1.sale_product_no IS NULL OR TRIM(r1.sale_product_no) = '' OR (s.sale_product_no IS NOT NULL AND CAST(s.sale_product_no AS BINARY) <> CAST(r1.sale_product_no AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'catalog_product_attribute', COUNT(*) FROM catalog_product_attribute s
LEFT JOIN catalog_spu r1 ON r1.id = s.spu_id
WHERE (s.spu_id IS NOT NULL AND (r1.code IS NULL OR TRIM(r1.code) = '' OR (s.product_code IS NOT NULL AND CAST(s.product_code AS BINARY) <> CAST(r1.code AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'catalog_promo_gift_rule', COUNT(*) FROM catalog_promo_gift_rule s
LEFT JOIN catalog_sku r1 ON r1.id = s.trigger_sku_id
LEFT JOIN catalog_sku r2 ON r2.id = s.gift_sku_id
WHERE (s.trigger_sku_id IS NOT NULL AND (r1.sku_code IS NULL OR TRIM(r1.sku_code) = ''))
   OR (s.gift_sku_id IS NOT NULL AND (r2.sku_code IS NULL OR TRIM(r2.sku_code) = ''));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'catalog_sku', COUNT(*) FROM catalog_sku s
LEFT JOIN catalog_spu r1 ON r1.id = s.spu_id
WHERE (s.spu_id IS NOT NULL AND (r1.code IS NULL OR TRIM(r1.code) = '' OR (s.product_code IS NOT NULL AND CAST(s.product_code AS BINARY) <> CAST(r1.code AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'catalog_spu', COUNT(*) FROM catalog_spu s
LEFT JOIN catalog_category r1 ON r1.id = s.category_id
LEFT JOIN supply_supplier r2 ON r2.id = s.supplier_id
WHERE (s.category_id IS NOT NULL AND (r1.code IS NULL OR TRIM(r1.code) = '' OR (s.category_code IS NOT NULL AND CAST(s.category_code AS BINARY) <> CAST(r1.code AS BINARY))))
   OR (s.supplier_id IS NOT NULL AND (r2.supplier_code IS NULL OR TRIM(r2.supplier_code) = '' OR (s.supplier_code IS NOT NULL AND CAST(s.supplier_code AS BINARY) <> CAST(r2.supplier_code AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'contract_order_agreement', COUNT(*) FROM contract_order_agreement s
LEFT JOIN trade_order r1 ON r1.id = s.order_id
LEFT JOIN customer_club r2 ON r2.id = s.club_id
LEFT JOIN contract_template_version r3 ON r3.id = s.template_version_id
LEFT JOIN identity_user r4 ON r4.id = s.signer_user_id
WHERE (s.order_id IS NOT NULL AND (r1.order_no IS NULL OR TRIM(r1.order_no) = '' OR (s.order_no IS NOT NULL AND CAST(s.order_no AS BINARY) <> CAST(r1.order_no AS BINARY))))
   OR (s.club_id IS NOT NULL AND (r2.club_code IS NULL OR TRIM(r2.club_code) = '' OR (s.club_code IS NOT NULL AND CAST(s.club_code AS BINARY) <> CAST(r2.club_code AS BINARY))))
   OR (s.template_version_id IS NOT NULL AND (r3.template_code IS NULL OR TRIM(r3.template_code) = '' OR (s.template_code IS NOT NULL AND CAST(s.template_code AS BINARY) <> CAST(r3.template_code AS BINARY))))
   OR (s.template_version_id IS NOT NULL AND (r3.version_no IS NULL OR (s.template_version_no IS NOT NULL AND CAST(s.template_version_no AS BINARY) <> CAST(r3.version_no AS BINARY))))
   OR (s.signer_user_id IS NOT NULL AND (r4.user_no IS NULL OR TRIM(r4.user_no) = '' OR (s.signer_user_no IS NOT NULL AND CAST(s.signer_user_no AS BINARY) <> CAST(r4.user_no AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'credit_account', COUNT(*) FROM credit_account s
LEFT JOIN customer_club r1 ON r1.id = s.club_id
WHERE (s.club_id IS NOT NULL AND (r1.club_code IS NULL OR TRIM(r1.club_code) = '' OR (s.club_code IS NOT NULL AND CAST(s.club_code AS BINARY) <> CAST(r1.club_code AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'credit_movement', COUNT(*) FROM credit_movement s
LEFT JOIN trade_order r1 ON r1.id = s.order_id
WHERE (s.order_id IS NOT NULL AND (r1.order_no IS NULL OR TRIM(r1.order_no) = '' OR (s.order_no IS NOT NULL AND CAST(s.order_no AS BINARY) <> CAST(r1.order_no AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'credit_repayment_reminder', COUNT(*) FROM credit_repayment_reminder s
LEFT JOIN customer_club r1 ON r1.id = s.club_id
LEFT JOIN trade_order r2 ON r2.id = s.order_id
WHERE (s.club_id IS NOT NULL AND (r1.club_code IS NULL OR TRIM(r1.club_code) = '' OR (s.club_code IS NOT NULL AND CAST(s.club_code AS BINARY) <> CAST(r1.club_code AS BINARY))))
   OR (s.order_id IS NOT NULL AND (r2.order_no IS NULL OR TRIM(r2.order_no) = '' OR (s.order_no IS NOT NULL AND CAST(s.order_no AS BINARY) <> CAST(r2.order_no AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'credit_reservation', COUNT(*) FROM credit_reservation s
LEFT JOIN trade_order r1 ON r1.id = s.order_id
WHERE (s.order_id IS NOT NULL AND (r1.order_no IS NULL OR TRIM(r1.order_no) = '' OR (s.order_no IS NOT NULL AND CAST(s.order_no AS BINARY) <> CAST(r1.order_no AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'customer_club_order_access_grant', COUNT(*) FROM customer_club_order_access_grant s
LEFT JOIN trade_order r1 ON r1.id = s.order_id
LEFT JOIN customer_club r2 ON r2.id = s.club_id
LEFT JOIN identity_user r3 ON r3.id = s.grantee_user_id
WHERE (s.order_id IS NOT NULL AND (r1.order_no IS NULL OR TRIM(r1.order_no) = '' OR (s.order_no IS NOT NULL AND CAST(s.order_no AS BINARY) <> CAST(r1.order_no AS BINARY))))
   OR (s.club_id IS NOT NULL AND (r2.club_code IS NULL OR TRIM(r2.club_code) = ''))
   OR (s.grantee_user_id IS NOT NULL AND (r3.user_no IS NULL OR TRIM(r3.user_no) = ''));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'finance_after_sale_adjustment', COUNT(*) FROM finance_after_sale_adjustment s
LEFT JOIN aftersale_request r1 ON r1.id = s.aftersale_id
LEFT JOIN trade_order r2 ON r2.id = s.order_id
LEFT JOIN finance_receivable r3 ON r3.id = s.receivable_id
LEFT JOIN finance_refund_txn r4 ON r4.id = s.refund_txn_id
WHERE (s.aftersale_id IS NOT NULL AND (r1.aftersale_no IS NULL OR TRIM(r1.aftersale_no) = '' OR (s.aftersale_no IS NOT NULL AND CAST(s.aftersale_no AS BINARY) <> CAST(r1.aftersale_no AS BINARY))))
   OR (s.order_id IS NOT NULL AND (r2.order_no IS NULL OR TRIM(r2.order_no) = '' OR (s.order_no IS NOT NULL AND CAST(s.order_no AS BINARY) <> CAST(r2.order_no AS BINARY))))
   OR (s.receivable_id IS NOT NULL AND (r3.receivable_no IS NULL OR TRIM(r3.receivable_no) = '' OR (s.receivable_no IS NOT NULL AND CAST(s.receivable_no AS BINARY) <> CAST(r3.receivable_no AS BINARY))))
   OR (s.refund_txn_id IS NOT NULL AND (r4.refund_no IS NULL OR TRIM(r4.refund_no) = '' OR (s.refund_no IS NOT NULL AND CAST(s.refund_no AS BINARY) <> CAST(r4.refund_no AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'finance_invoice_document', COUNT(*) FROM finance_invoice_document s
LEFT JOIN finance_invoice_request r1 ON r1.id = s.request_id
LEFT JOIN finance_invoice_document r2 ON r2.id = s.red_for_doc_id
WHERE (s.request_id IS NOT NULL AND (r1.request_no IS NULL OR TRIM(r1.request_no) = '' OR (s.request_no IS NOT NULL AND CAST(s.request_no AS BINARY) <> CAST(r1.request_no AS BINARY))))
   OR (s.red_for_doc_id IS NOT NULL AND (r2.invoice_no IS NULL OR TRIM(r2.invoice_no) = '' OR (s.red_for_invoice_no IS NOT NULL AND CAST(s.red_for_invoice_no AS BINARY) <> CAST(r2.invoice_no AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'finance_invoice_document_order', COUNT(*) FROM finance_invoice_document_order s
LEFT JOIN finance_invoice_document r1 ON r1.id = s.document_id
LEFT JOIN trade_order r2 ON r2.id = s.order_id
WHERE (s.document_id IS NOT NULL AND (r1.invoice_no IS NULL OR TRIM(r1.invoice_no) = '' OR (s.invoice_no IS NOT NULL AND CAST(s.invoice_no AS BINARY) <> CAST(r1.invoice_no AS BINARY))))
   OR (s.order_id IS NOT NULL AND (r2.order_no IS NULL OR TRIM(r2.order_no) = '' OR (s.order_no IS NOT NULL AND CAST(s.order_no AS BINARY) <> CAST(r2.order_no AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'finance_invoice_file_version', COUNT(*) FROM finance_invoice_file_version s
LEFT JOIN finance_invoice_document r1 ON r1.id = s.document_id
WHERE (s.document_id IS NOT NULL AND (r1.invoice_no IS NULL OR TRIM(r1.invoice_no) = '' OR (s.invoice_no IS NOT NULL AND CAST(s.invoice_no AS BINARY) <> CAST(r1.invoice_no AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'finance_invoice_order', COUNT(*) FROM finance_invoice_order s
LEFT JOIN finance_invoice_request r1 ON r1.id = s.request_id
LEFT JOIN trade_order r2 ON r2.id = s.order_id
WHERE (s.request_id IS NOT NULL AND (r1.request_no IS NULL OR TRIM(r1.request_no) = '' OR (s.request_no IS NOT NULL AND CAST(s.request_no AS BINARY) <> CAST(r1.request_no AS BINARY))))
   OR (s.order_id IS NOT NULL AND (r2.order_no IS NULL OR TRIM(r2.order_no) = '' OR (s.order_no IS NOT NULL AND CAST(s.order_no AS BINARY) <> CAST(r2.order_no AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'finance_invoice_request', COUNT(*) FROM finance_invoice_request s
LEFT JOIN identity_user r1 ON r1.id = s.user_id
LEFT JOIN customer_club r2 ON r2.id = s.club_id
WHERE (s.user_id IS NOT NULL AND (r1.user_no IS NULL OR TRIM(r1.user_no) = '' OR (s.user_no IS NOT NULL AND CAST(s.user_no AS BINARY) <> CAST(r1.user_no AS BINARY))))
   OR (s.club_id IS NOT NULL AND (r2.club_code IS NULL OR TRIM(r2.club_code) = '' OR (s.club_code IS NOT NULL AND CAST(s.club_code AS BINARY) <> CAST(r2.club_code AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'finance_invoice_request_event', COUNT(*) FROM finance_invoice_request_event s
LEFT JOIN finance_invoice_request r1 ON r1.id = s.request_id
WHERE (s.request_id IS NOT NULL AND (r1.request_no IS NULL OR TRIM(r1.request_no) = '' OR (s.request_no IS NOT NULL AND CAST(s.request_no AS BINARY) <> CAST(r1.request_no AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'finance_payment_txn', COUNT(*) FROM finance_payment_txn s
LEFT JOIN trade_order t ON t.id = s.order_id
LEFT JOIN hawk_renewal_order h ON h.id = s.order_id AND s.biz_type = 'HAWK_RENEWAL'
LEFT JOIN trade_order_price_version p ON p.id = s.price_version_id AND p.order_id = s.order_id
WHERE s.biz_type NOT IN ('SALES_ORDER','HAWK_RENEWAL')
   OR (s.biz_type = 'SALES_ORDER' AND (
       NULLIF(TRIM(t.order_no),'') IS NULL
       OR (s.order_no IS NOT NULL AND CAST(s.order_no AS BINARY) <> CAST(t.order_no AS BINARY))
       OR (s.price_version_id IS NOT NULL AND (p.version_no IS NULL
           OR (s.price_version_no IS NOT NULL AND s.price_version_no <> p.version_no)))))
   -- V1700 曾按相同内部 ID 填入商城单号，只允许纠正可证明来自该历史关联的错号。
   OR (s.biz_type = 'HAWK_RENEWAL' AND (
       NULLIF(TRIM(h.renewal_no),'') IS NULL OR s.price_version_id IS NOT NULL OR s.price_version_no IS NOT NULL
       OR (s.order_no IS NOT NULL AND CAST(s.order_no AS BINARY) <> CAST(h.renewal_no AS BINARY)
           AND (t.order_no IS NULL OR CAST(s.order_no AS BINARY) <> CAST(t.order_no AS BINARY)))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'finance_receipt', COUNT(*) FROM finance_receipt s
LEFT JOIN customer_club r1 ON r1.id = s.club_id
WHERE (s.club_id IS NOT NULL AND (r1.club_code IS NULL OR TRIM(r1.club_code) = '' OR (s.club_code IS NOT NULL AND CAST(s.club_code AS BINARY) <> CAST(r1.club_code AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'finance_receipt_allocation', COUNT(*) FROM finance_receipt_allocation s
LEFT JOIN finance_receipt r1 ON r1.id = s.receipt_id
LEFT JOIN finance_receivable r2 ON r2.id = s.receivable_id
WHERE (s.receipt_id IS NOT NULL AND (r1.receipt_no IS NULL OR TRIM(r1.receipt_no) = '' OR (s.receipt_no IS NOT NULL AND CAST(s.receipt_no AS BINARY) <> CAST(r1.receipt_no AS BINARY))))
   OR (s.receivable_id IS NOT NULL AND (r2.receivable_no IS NULL OR TRIM(r2.receivable_no) = '' OR (s.receivable_no IS NOT NULL AND CAST(s.receivable_no AS BINARY) <> CAST(r2.receivable_no AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'finance_receipt_attachment', COUNT(*) FROM finance_receipt_attachment s
LEFT JOIN finance_receipt r1 ON r1.id = s.receipt_id
WHERE (s.receipt_id IS NOT NULL AND (r1.receipt_no IS NULL OR TRIM(r1.receipt_no) = '' OR (s.receipt_no IS NOT NULL AND CAST(s.receipt_no AS BINARY) <> CAST(r1.receipt_no AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'finance_receivable', COUNT(*) FROM finance_receivable s
LEFT JOIN trade_order r1 ON r1.id = s.order_id
LEFT JOIN customer_club r2 ON r2.id = s.club_id
WHERE (s.order_id IS NOT NULL AND (r1.order_no IS NULL OR TRIM(r1.order_no) = '' OR (s.order_no IS NOT NULL AND CAST(s.order_no AS BINARY) <> CAST(r1.order_no AS BINARY))))
   OR (s.club_id IS NOT NULL AND (r2.club_code IS NULL OR TRIM(r2.club_code) = '' OR (s.club_code IS NOT NULL AND CAST(s.club_code AS BINARY) <> CAST(r2.club_code AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'finance_receivable_part', COUNT(*) FROM finance_receivable_part s
LEFT JOIN finance_receivable r1 ON r1.id = s.receivable_id
WHERE (s.receivable_id IS NOT NULL AND (r1.receivable_no IS NULL OR TRIM(r1.receivable_no) = '' OR (s.receivable_no IS NOT NULL AND CAST(s.receivable_no AS BINARY) <> CAST(r1.receivable_no AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'finance_refund_txn', COUNT(*) FROM finance_refund_txn s
LEFT JOIN finance_payment_txn p ON p.id = s.payment_txn_id AND p.order_id = s.order_id
LEFT JOIN trade_order t ON t.id = s.order_id
LEFT JOIN hawk_renewal_order h ON h.id = s.order_id AND p.biz_type = 'HAWK_RENEWAL'
LEFT JOIN aftersale_request a ON a.id = s.aftersale_id AND a.order_id = s.order_id
WHERE NULLIF(TRIM(p.txn_no),'') IS NULL
   OR (s.payment_txn_no IS NOT NULL AND CAST(s.payment_txn_no AS BINARY) <> CAST(p.txn_no AS BINARY))
   OR (p.biz_type = 'SALES_ORDER' AND s.order_no IS NOT NULL AND CAST(s.order_no AS BINARY) <> CAST(t.order_no AS BINARY))
   OR (p.biz_type = 'HAWK_RENEWAL' AND (s.aftersale_id IS NOT NULL OR s.aftersale_no IS NOT NULL
       OR (s.order_no IS NOT NULL AND CAST(s.order_no AS BINARY) <> CAST(h.renewal_no AS BINARY)
           AND (t.order_no IS NULL OR CAST(s.order_no AS BINARY) <> CAST(t.order_no AS BINARY)))))
   OR (s.aftersale_id IS NOT NULL AND (NULLIF(TRIM(a.aftersale_no),'') IS NULL
       OR (s.aftersale_no IS NOT NULL AND CAST(s.aftersale_no AS BINARY) <> CAST(a.aftersale_no AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'finance_supplier_invoice', COUNT(*) FROM finance_supplier_invoice s
LEFT JOIN finance_supplier_payable r1 ON r1.id = s.payable_id
LEFT JOIN supply_supplier r2 ON r2.id = s.supplier_id
WHERE (s.payable_id IS NOT NULL AND (r1.payable_no IS NULL OR TRIM(r1.payable_no) = '' OR (s.payable_no IS NOT NULL AND CAST(s.payable_no AS BINARY) <> CAST(r1.payable_no AS BINARY))))
   OR (s.supplier_id IS NOT NULL AND (r2.supplier_code IS NULL OR TRIM(r2.supplier_code) = '' OR (s.supplier_code IS NOT NULL AND CAST(s.supplier_code AS BINARY) <> CAST(r2.supplier_code AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'finance_supplier_payable', COUNT(*) FROM finance_supplier_payable s
LEFT JOIN supply_supplier r1 ON r1.id = s.supplier_id
LEFT JOIN supply_purchase_receipt r2 ON r2.id = s.purchase_receipt_id
WHERE (s.supplier_id IS NOT NULL AND (r1.supplier_code IS NULL OR TRIM(r1.supplier_code) = '' OR (s.supplier_code IS NOT NULL AND CAST(s.supplier_code AS BINARY) <> CAST(r1.supplier_code AS BINARY))))
   OR (s.purchase_receipt_id IS NOT NULL AND (r2.receipt_no IS NULL OR TRIM(r2.receipt_no) = '' OR (s.purchase_receipt_no IS NOT NULL AND CAST(s.purchase_receipt_no AS BINARY) <> CAST(r2.receipt_no AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'finance_supplier_payment', COUNT(*) FROM finance_supplier_payment s
LEFT JOIN finance_supplier_payable r1 ON r1.id = s.payable_id
LEFT JOIN supply_supplier r2 ON r2.id = s.supplier_id
WHERE (s.payable_id IS NOT NULL AND (r1.payable_no IS NULL OR TRIM(r1.payable_no) = '' OR (s.payable_no IS NOT NULL AND CAST(s.payable_no AS BINARY) <> CAST(r1.payable_no AS BINARY))))
   OR (s.supplier_id IS NOT NULL AND (r2.supplier_code IS NULL OR TRIM(r2.supplier_code) = '' OR (s.supplier_code IS NOT NULL AND CAST(s.supplier_code AS BINARY) <> CAST(r2.supplier_code AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'finance_supplier_payment_voucher', COUNT(*) FROM finance_supplier_payment_voucher s
LEFT JOIN finance_supplier_payment r1 ON r1.id = s.payment_id
WHERE (s.payment_id IS NOT NULL AND (r1.payment_no IS NULL OR TRIM(r1.payment_no) = '' OR (s.payment_no IS NOT NULL AND CAST(s.payment_no AS BINARY) <> CAST(r1.payment_no AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'operations_hot_recommendation', COUNT(*) FROM operations_hot_recommendation s
LEFT JOIN catalog_listing r1 ON r1.id = s.listing_id
WHERE (s.listing_id IS NOT NULL AND (r1.sale_product_no IS NULL OR TRIM(r1.sale_product_no) = '' OR (s.sale_product_no IS NOT NULL AND CAST(s.sale_product_no AS BINARY) <> CAST(r1.sale_product_no AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'operations_user_browse_event', COUNT(*) FROM operations_user_browse_event s
LEFT JOIN catalog_listing r1 ON r1.id = s.listing_id
WHERE (s.listing_id IS NOT NULL AND (r1.sale_product_no IS NULL OR TRIM(r1.sale_product_no) = '' OR (s.sale_product_no IS NOT NULL AND CAST(s.sale_product_no AS BINARY) <> CAST(r1.sale_product_no AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'supply_delivery_exception', COUNT(*) FROM supply_delivery_exception s
LEFT JOIN trade_order r1 ON r1.id = s.order_id
WHERE (s.order_id IS NOT NULL AND (r1.order_no IS NULL OR TRIM(r1.order_no) = '' OR (s.order_no IS NOT NULL AND CAST(s.order_no AS BINARY) <> CAST(r1.order_no AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'supply_fulfillment_task', COUNT(*) FROM supply_fulfillment_task s
LEFT JOIN trade_order r1 ON r1.id = s.order_id
WHERE (s.order_id IS NOT NULL AND (r1.order_no IS NULL OR TRIM(r1.order_no) = '' OR (s.order_no IS NOT NULL AND CAST(s.order_no AS BINARY) <> CAST(r1.order_no AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'supply_order_gift_movement', COUNT(*) FROM supply_order_gift_movement s
LEFT JOIN trade_order r1 ON r1.id = s.order_id
LEFT JOIN aftersale_request r2 ON r2.id = s.aftersale_id
LEFT JOIN catalog_sku r3 ON r3.id = s.gift_sku_id
WHERE (s.order_id IS NOT NULL AND (r1.order_no IS NULL OR TRIM(r1.order_no) = '' OR (s.order_no IS NOT NULL AND CAST(s.order_no AS BINARY) <> CAST(r1.order_no AS BINARY))))
   OR (s.aftersale_id IS NOT NULL AND (r2.aftersale_no IS NULL OR TRIM(r2.aftersale_no) = '' OR (s.aftersale_no IS NOT NULL AND CAST(s.aftersale_no AS BINARY) <> CAST(r2.aftersale_no AS BINARY))))
   OR (s.gift_sku_id IS NOT NULL AND (r3.sku_code IS NULL OR TRIM(r3.sku_code) = '' OR (s.sku_code IS NOT NULL AND CAST(s.sku_code AS BINARY) <> CAST(r3.sku_code AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'supply_shipment', COUNT(*) FROM supply_shipment s
LEFT JOIN trade_order r1 ON r1.id = s.order_id
WHERE (s.order_id IS NOT NULL AND (r1.order_no IS NULL OR TRIM(r1.order_no) = '' OR (s.order_no IS NOT NULL AND CAST(s.order_no AS BINARY) <> CAST(r1.order_no AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'support_ticket', COUNT(*) FROM support_ticket s
LEFT JOIN trade_order r1 ON r1.id = s.order_id
WHERE (s.order_id IS NOT NULL AND (r1.order_no IS NULL OR TRIM(r1.order_no) = '' OR (s.order_no IS NOT NULL AND CAST(s.order_no AS BINARY) <> CAST(r1.order_no AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'trade_cart_item', COUNT(*) FROM trade_cart_item s
LEFT JOIN identity_user r1 ON r1.id = s.user_id
LEFT JOIN customer_club r2 ON r2.id = s.club_id
LEFT JOIN catalog_listing r3 ON r3.id = s.listing_id
LEFT JOIN catalog_sku r4 ON r4.id = s.sku_id
WHERE (s.user_id IS NOT NULL AND (r1.user_no IS NULL OR TRIM(r1.user_no) = '' OR (s.user_no IS NOT NULL AND CAST(s.user_no AS BINARY) <> CAST(r1.user_no AS BINARY))))
   OR (s.club_id <> 0 AND (r2.club_code IS NULL OR TRIM(r2.club_code) = '' OR (s.club_code IS NOT NULL AND CAST(s.club_code AS BINARY) <> CAST(r2.club_code AS BINARY))))
   OR (s.club_id = 0 AND COALESCE(s.club_code, '') <> '')
   OR (s.listing_id IS NOT NULL AND (r3.sale_product_no IS NULL OR TRIM(r3.sale_product_no) = '' OR (s.sale_product_no IS NOT NULL AND CAST(s.sale_product_no AS BINARY) <> CAST(r3.sale_product_no AS BINARY))))
   OR (s.sku_id IS NOT NULL AND (r4.sku_code IS NULL OR TRIM(r4.sku_code) = '' OR (s.sku_code IS NOT NULL AND CAST(s.sku_code AS BINARY) <> CAST(r4.sku_code AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'trade_club_order_verification', COUNT(*) FROM trade_club_order_verification s
LEFT JOIN trade_order r1 ON r1.id = s.order_id
LEFT JOIN customer_club r2 ON r2.id = s.club_id
LEFT JOIN identity_user r3 ON r3.id = s.buyer_id
WHERE (s.order_id IS NOT NULL AND (r1.order_no IS NULL OR TRIM(r1.order_no) = '' OR (s.order_no IS NOT NULL AND CAST(s.order_no AS BINARY) <> CAST(r1.order_no AS BINARY))))
   OR (s.club_id IS NOT NULL AND (r2.club_code IS NULL OR TRIM(r2.club_code) = '' OR (s.club_code IS NOT NULL AND CAST(s.club_code AS BINARY) <> CAST(r2.club_code AS BINARY))))
   OR (s.buyer_id IS NOT NULL AND (r3.user_no IS NULL OR TRIM(r3.user_no) = '' OR (s.buyer_no IS NOT NULL AND CAST(s.buyer_no AS BINARY) <> CAST(r3.user_no AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'trade_delivery_acceptance', COUNT(*) FROM trade_delivery_acceptance s
LEFT JOIN trade_order r1 ON r1.id = s.order_id
LEFT JOIN supply_shipment r2 ON r2.id = s.shipment_id
WHERE (s.order_id IS NOT NULL AND (r1.order_no IS NULL OR TRIM(r1.order_no) = '' OR (s.order_no IS NOT NULL AND CAST(s.order_no AS BINARY) <> CAST(r1.order_no AS BINARY))))
   OR (s.shipment_id IS NOT NULL AND (r2.shipment_no IS NULL OR TRIM(r2.shipment_no) = '' OR (s.shipment_no IS NOT NULL AND CAST(s.shipment_no AS BINARY) <> CAST(r2.shipment_no AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'trade_order', COUNT(*) FROM trade_order s
LEFT JOIN identity_user r1 ON r1.id = s.user_id
LEFT JOIN customer_club r2 ON r2.id = s.club_id
LEFT JOIN trade_policy_version r3 ON r3.id = s.policy_version_id
LEFT JOIN trade_order_price_version r4 ON r4.id = s.current_price_version_id AND r4.order_id = s.id
WHERE (s.user_id IS NOT NULL AND (r1.user_no IS NULL OR TRIM(r1.user_no) = '' OR (s.user_no IS NOT NULL AND CAST(s.user_no AS BINARY) <> CAST(r1.user_no AS BINARY))))
   OR (s.club_id IS NOT NULL AND (r2.club_code IS NULL OR TRIM(r2.club_code) = '' OR (s.club_code IS NOT NULL AND CAST(s.club_code AS BINARY) <> CAST(r2.club_code AS BINARY))))
   OR (s.policy_version_id IS NOT NULL AND (r3.policy_version IS NULL OR TRIM(r3.policy_version) = '' OR (s.policy_version IS NOT NULL AND CAST(s.policy_version AS BINARY) <> CAST(r3.policy_version AS BINARY))))
   OR (s.current_price_version_id IS NOT NULL AND (r4.version_no IS NULL OR (s.current_price_version_no IS NOT NULL AND CAST(s.current_price_version_no AS BINARY) <> CAST(r4.version_no AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'trade_order_address_snapshot', COUNT(*) FROM trade_order_address_snapshot s
LEFT JOIN trade_order r1 ON r1.id = s.order_id
WHERE (s.order_id IS NOT NULL AND (r1.order_no IS NULL OR TRIM(r1.order_no) = '' OR (s.order_no IS NOT NULL AND CAST(s.order_no AS BINARY) <> CAST(r1.order_no AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'trade_order_gift', COUNT(*) FROM trade_order_gift s
LEFT JOIN trade_order r1 ON r1.id = s.order_id
LEFT JOIN catalog_promo_gift_rule r2 ON r2.id = s.promo_rule_id
LEFT JOIN catalog_sku r3 ON r3.id = s.gift_sku_id
WHERE (s.order_id IS NOT NULL AND (r1.order_no IS NULL OR TRIM(r1.order_no) = '' OR (s.order_no IS NOT NULL AND CAST(s.order_no AS BINARY) <> CAST(r1.order_no AS BINARY))))
   OR (s.promo_rule_id IS NOT NULL AND (r2.rule_no IS NULL OR TRIM(r2.rule_no) = '' OR (s.rule_no IS NOT NULL AND CAST(s.rule_no AS BINARY) <> CAST(r2.rule_no AS BINARY))))
   OR (s.gift_sku_id IS NOT NULL AND (r3.sku_code IS NULL OR TRIM(r3.sku_code) = '' OR (s.sku_code IS NOT NULL AND CAST(s.sku_code AS BINARY) <> CAST(r3.sku_code AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'trade_order_item', COUNT(*) FROM trade_order_item s
LEFT JOIN trade_order r1 ON r1.id = s.order_id
LEFT JOIN catalog_listing r2 ON r2.id = s.listing_id
LEFT JOIN catalog_spu r3 ON r3.id = s.spu_id
LEFT JOIN catalog_sku r4 ON r4.id = s.sku_id
WHERE (s.order_id IS NOT NULL AND (r1.order_no IS NULL OR TRIM(r1.order_no) = '' OR (s.order_no IS NOT NULL AND CAST(s.order_no AS BINARY) <> CAST(r1.order_no AS BINARY))))
   OR (s.listing_id IS NOT NULL AND (r2.sale_product_no IS NULL OR TRIM(r2.sale_product_no) = '' OR (s.sale_product_no IS NOT NULL AND CAST(s.sale_product_no AS BINARY) <> CAST(r2.sale_product_no AS BINARY))))
   OR (s.spu_id IS NOT NULL AND (r3.code IS NULL OR TRIM(r3.code) = '' OR (s.product_code IS NOT NULL AND CAST(s.product_code AS BINARY) <> CAST(r3.code AS BINARY))))
   OR (s.sku_id IS NOT NULL AND (r4.sku_code IS NULL OR TRIM(r4.sku_code) = '' OR (s.sku_code IS NOT NULL AND CAST(s.sku_code AS BINARY) <> CAST(r4.sku_code AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'trade_order_price_version', COUNT(*) FROM trade_order_price_version s
LEFT JOIN trade_order r1 ON r1.id = s.order_id
LEFT JOIN catalog_cash_discount_rule r2 ON r2.id = s.sales_rule_id
WHERE (s.order_id IS NOT NULL AND (r1.order_no IS NULL OR TRIM(r1.order_no) = '' OR (s.order_no IS NOT NULL AND CAST(s.order_no AS BINARY) <> CAST(r1.order_no AS BINARY))))
   OR (s.sales_rule_id IS NOT NULL AND (r2.rule_code IS NULL OR TRIM(r2.rule_code) = '' OR (s.sales_rule_code IS NOT NULL AND CAST(s.sales_rule_code AS BINARY) <> CAST(r2.rule_code AS BINARY))));

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'trade_order_status_log', COUNT(*) FROM trade_order_status_log s
LEFT JOIN trade_order r1 ON r1.id = s.order_id
WHERE (s.order_id IS NOT NULL AND (r1.order_no IS NULL OR TRIM(r1.order_no) = '' OR (s.order_no IS NOT NULL AND CAST(s.order_no AS BINARY) <> CAST(r1.order_no AS BINARY))));

-- 进项和销项分别按票号唯一，历史重复、空白或带首尾空格的票号需先由业务方核对。
INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'supplier_invoice_number', COUNT(*) FROM (
    SELECT invoice_no FROM finance_supplier_invoice GROUP BY invoice_no
    HAVING COUNT(*) > 1 OR CHAR_LENGTH(TRIM(invoice_no)) = 0
        OR OCTET_LENGTH(TRIM(invoice_no)) <> OCTET_LENGTH(invoice_no)
) AS invalid_numbers;

INSERT INTO mall_link_check (source_table, invalid_count)
SELECT 'issued_invoice_number', COUNT(*) FROM finance_invoice_document
WHERE CHAR_LENGTH(TRIM(invoice_no)) = 0 OR OCTET_LENGTH(TRIM(invoice_no)) <> OCTET_LENGTH(invoice_no);

DROP TEMPORARY TABLE mall_link_check;

-- 仅补空值，保留已存的编号、业务修改时间与版本。

UPDATE aftersale_event s
LEFT JOIN aftersale_request r1 ON r1.id = s.aftersale_id
SET s.aftersale_no = COALESCE(s.aftersale_no, r1.aftersale_no),
    s.updated_at = s.updated_at
WHERE (s.aftersale_no IS NULL AND s.aftersale_id IS NOT NULL);

UPDATE aftersale_evidence s
LEFT JOIN aftersale_request r1 ON r1.id = s.aftersale_id
SET s.aftersale_no = COALESCE(s.aftersale_no, r1.aftersale_no),
    s.updated_at = s.updated_at
WHERE (s.aftersale_no IS NULL AND s.aftersale_id IS NOT NULL);

UPDATE aftersale_request s
LEFT JOIN trade_order r1 ON r1.id = s.order_id
LEFT JOIN identity_user r2 ON r2.id = s.user_id
LEFT JOIN customer_club r3 ON r3.id = s.club_id
SET s.order_no = COALESCE(s.order_no, r1.order_no),
    s.user_no = COALESCE(s.user_no, r2.user_no),
    s.club_code = COALESCE(s.club_code, r3.club_code),
    s.updated_at = s.updated_at
WHERE (s.order_no IS NULL AND s.order_id IS NOT NULL)
   OR (s.user_no IS NULL AND s.user_id IS NOT NULL)
   OR (s.club_code IS NULL AND s.club_id IS NOT NULL);

UPDATE aftersale_request_item s
LEFT JOIN aftersale_request r1 ON r1.id = s.aftersale_id
LEFT JOIN supply_shipment r2 ON r2.id = s.shipment_id
LEFT JOIN catalog_sku r3 ON r3.id = s.sku_id
SET s.aftersale_no = COALESCE(s.aftersale_no, r1.aftersale_no),
    s.shipment_no = COALESCE(s.shipment_no, r2.shipment_no),
    s.sku_code = COALESCE(s.sku_code, r3.sku_code),
    s.updated_at = s.updated_at
WHERE (s.aftersale_no IS NULL AND s.aftersale_id IS NOT NULL)
   OR (s.shipment_no IS NULL AND s.shipment_id IS NOT NULL)
   OR (s.sku_code IS NULL AND s.sku_id IS NOT NULL);

UPDATE catalog_category s
LEFT JOIN catalog_category r1 ON r1.id = s.parent_id
SET s.parent_code = COALESCE(s.parent_code, r1.code),
    s.updated_at = s.updated_at
WHERE (s.parent_code IS NULL AND s.parent_id IS NOT NULL);

UPDATE catalog_listing s
LEFT JOIN catalog_sku r1 ON r1.id = s.sku_id
LEFT JOIN catalog_spu r2 ON r2.id = s.spu_id
SET s.sku_code = COALESCE(s.sku_code, r1.sku_code),
    s.product_code = COALESCE(s.product_code, r2.code),
    s.updated_at = s.updated_at
WHERE (s.sku_code IS NULL AND s.sku_id IS NOT NULL)
   OR (s.product_code IS NULL AND s.spu_id IS NOT NULL);

UPDATE catalog_listing_image s
LEFT JOIN catalog_listing r1 ON r1.id = s.listing_id
SET s.sale_product_no = COALESCE(s.sale_product_no, r1.sale_product_no),
    s.updated_at = s.updated_at
WHERE (s.sale_product_no IS NULL AND s.listing_id IS NOT NULL);

UPDATE catalog_product_attribute s
LEFT JOIN catalog_spu r1 ON r1.id = s.spu_id
SET s.product_code = COALESCE(s.product_code, r1.code),
    s.updated_at = s.updated_at
WHERE (s.product_code IS NULL AND s.spu_id IS NOT NULL);

ALTER TABLE catalog_promo_gift_rule
    ADD COLUMN trigger_sku_code VARCHAR(64) NULL AFTER trigger_sku_id,
    ADD COLUMN gift_sku_code VARCHAR(64) NULL AFTER gift_sku_id;

UPDATE catalog_promo_gift_rule s
LEFT JOIN catalog_sku r1 ON r1.id = s.trigger_sku_id
LEFT JOIN catalog_sku r2 ON r2.id = s.gift_sku_id
SET s.trigger_sku_code = COALESCE(s.trigger_sku_code, r1.sku_code),
    s.gift_sku_code = COALESCE(s.gift_sku_code, r2.sku_code),
    s.updated_at = s.updated_at
WHERE (s.trigger_sku_code IS NULL AND s.trigger_sku_id IS NOT NULL)
   OR (s.gift_sku_code IS NULL AND s.gift_sku_id IS NOT NULL);

UPDATE catalog_sku s
LEFT JOIN catalog_spu r1 ON r1.id = s.spu_id
SET s.product_code = COALESCE(s.product_code, r1.code),
    s.updated_at = s.updated_at
WHERE (s.product_code IS NULL AND s.spu_id IS NOT NULL);

UPDATE catalog_spu s
LEFT JOIN catalog_category r1 ON r1.id = s.category_id
LEFT JOIN supply_supplier r2 ON r2.id = s.supplier_id
SET s.category_code = COALESCE(s.category_code, r1.code),
    s.supplier_code = COALESCE(s.supplier_code, r2.supplier_code),
    s.updated_at = s.updated_at
WHERE (s.category_code IS NULL AND s.category_id IS NOT NULL)
   OR (s.supplier_code IS NULL AND s.supplier_id IS NOT NULL);

UPDATE contract_order_agreement s
LEFT JOIN trade_order r1 ON r1.id = s.order_id
LEFT JOIN customer_club r2 ON r2.id = s.club_id
LEFT JOIN contract_template_version r3 ON r3.id = s.template_version_id
LEFT JOIN identity_user r4 ON r4.id = s.signer_user_id
SET s.order_no = COALESCE(s.order_no, r1.order_no),
    s.club_code = COALESCE(s.club_code, r2.club_code),
    s.template_code = COALESCE(s.template_code, r3.template_code),
    s.template_version_no = COALESCE(s.template_version_no, r3.version_no),
    s.signer_user_no = COALESCE(s.signer_user_no, r4.user_no),
    s.updated_at = s.updated_at
WHERE (s.order_no IS NULL AND s.order_id IS NOT NULL)
   OR (s.club_code IS NULL AND s.club_id IS NOT NULL)
   OR (s.template_code IS NULL AND s.template_version_id IS NOT NULL)
   OR (s.template_version_no IS NULL AND s.template_version_id IS NOT NULL)
   OR (s.signer_user_no IS NULL AND s.signer_user_id IS NOT NULL);

UPDATE credit_account s
LEFT JOIN customer_club r1 ON r1.id = s.club_id
SET s.club_code = COALESCE(s.club_code, r1.club_code),
    s.updated_at = s.updated_at
WHERE (s.club_code IS NULL AND s.club_id IS NOT NULL);

UPDATE credit_movement s
LEFT JOIN trade_order r1 ON r1.id = s.order_id
SET s.order_no = COALESCE(s.order_no, r1.order_no),
    s.updated_at = s.updated_at
WHERE (s.order_no IS NULL AND s.order_id IS NOT NULL);

UPDATE credit_repayment_reminder s
LEFT JOIN customer_club r1 ON r1.id = s.club_id
LEFT JOIN trade_order r2 ON r2.id = s.order_id
SET s.club_code = COALESCE(s.club_code, r1.club_code),
    s.order_no = COALESCE(s.order_no, r2.order_no),
    s.updated_at = s.updated_at
WHERE (s.club_code IS NULL AND s.club_id IS NOT NULL)
   OR (s.order_no IS NULL AND s.order_id IS NOT NULL);

UPDATE credit_reservation s
LEFT JOIN trade_order r1 ON r1.id = s.order_id
SET s.order_no = COALESCE(s.order_no, r1.order_no),
    s.updated_at = s.updated_at
WHERE (s.order_no IS NULL AND s.order_id IS NOT NULL);

ALTER TABLE customer_club_order_access_grant
    ADD COLUMN club_code VARCHAR(64) NULL AFTER club_id,
    ADD COLUMN grantee_user_no VARCHAR(32) NULL AFTER grantee_user_id;

UPDATE customer_club_order_access_grant s
LEFT JOIN trade_order r1 ON r1.id = s.order_id
LEFT JOIN customer_club r2 ON r2.id = s.club_id
LEFT JOIN identity_user r3 ON r3.id = s.grantee_user_id
SET s.order_no = COALESCE(s.order_no, r1.order_no),
    s.club_code = COALESCE(s.club_code, r2.club_code),
    s.grantee_user_no = COALESCE(s.grantee_user_no, r3.user_no),
    s.updated_at = s.updated_at
WHERE (s.order_no IS NULL AND s.order_id IS NOT NULL)
   OR (s.club_code IS NULL AND s.club_id IS NOT NULL)
   OR (s.grantee_user_no IS NULL AND s.grantee_user_id IS NOT NULL);

UPDATE finance_after_sale_adjustment s
LEFT JOIN aftersale_request r1 ON r1.id = s.aftersale_id
LEFT JOIN trade_order r2 ON r2.id = s.order_id
LEFT JOIN finance_receivable r3 ON r3.id = s.receivable_id
LEFT JOIN finance_refund_txn r4 ON r4.id = s.refund_txn_id
SET s.aftersale_no = COALESCE(s.aftersale_no, r1.aftersale_no),
    s.order_no = COALESCE(s.order_no, r2.order_no),
    s.receivable_no = COALESCE(s.receivable_no, r3.receivable_no),
    s.refund_no = COALESCE(s.refund_no, r4.refund_no),
    s.updated_at = s.updated_at
WHERE (s.aftersale_no IS NULL AND s.aftersale_id IS NOT NULL)
   OR (s.order_no IS NULL AND s.order_id IS NOT NULL)
   OR (s.receivable_no IS NULL AND s.receivable_id IS NOT NULL)
   OR (s.refund_no IS NULL AND s.refund_txn_id IS NOT NULL);

UPDATE finance_invoice_document s
LEFT JOIN finance_invoice_request r1 ON r1.id = s.request_id
LEFT JOIN finance_invoice_document r2 ON r2.id = s.red_for_doc_id
SET s.request_no = COALESCE(s.request_no, r1.request_no),
    s.red_for_invoice_no = COALESCE(s.red_for_invoice_no, r2.invoice_no),
    s.updated_at = s.updated_at
WHERE (s.request_no IS NULL AND s.request_id IS NOT NULL)
   OR (s.red_for_invoice_no IS NULL AND s.red_for_doc_id IS NOT NULL);

UPDATE finance_invoice_document_order s
LEFT JOIN finance_invoice_document r1 ON r1.id = s.document_id
LEFT JOIN trade_order r2 ON r2.id = s.order_id
SET s.invoice_no = COALESCE(s.invoice_no, r1.invoice_no),
    s.order_no = COALESCE(s.order_no, r2.order_no),
    s.updated_at = s.updated_at
WHERE (s.invoice_no IS NULL AND s.document_id IS NOT NULL)
   OR (s.order_no IS NULL AND s.order_id IS NOT NULL);

UPDATE finance_invoice_file_version s
LEFT JOIN finance_invoice_document r1 ON r1.id = s.document_id
SET s.invoice_no = COALESCE(s.invoice_no, r1.invoice_no),
    s.updated_at = s.updated_at
WHERE (s.invoice_no IS NULL AND s.document_id IS NOT NULL);

UPDATE finance_invoice_order s
LEFT JOIN finance_invoice_request r1 ON r1.id = s.request_id
LEFT JOIN trade_order r2 ON r2.id = s.order_id
SET s.request_no = COALESCE(s.request_no, r1.request_no),
    s.order_no = COALESCE(s.order_no, r2.order_no),
    s.updated_at = s.updated_at
WHERE (s.request_no IS NULL AND s.request_id IS NOT NULL)
   OR (s.order_no IS NULL AND s.order_id IS NOT NULL);

UPDATE finance_invoice_request s
LEFT JOIN identity_user r1 ON r1.id = s.user_id
LEFT JOIN customer_club r2 ON r2.id = s.club_id
SET s.user_no = COALESCE(s.user_no, r1.user_no),
    s.club_code = COALESCE(s.club_code, r2.club_code),
    s.updated_at = s.updated_at
WHERE (s.user_no IS NULL AND s.user_id IS NOT NULL)
   OR (s.club_code IS NULL AND s.club_id IS NOT NULL);

UPDATE finance_invoice_request_event s
LEFT JOIN finance_invoice_request r1 ON r1.id = s.request_id
SET s.request_no = COALESCE(s.request_no, r1.request_no),
    s.updated_at = s.updated_at
WHERE (s.request_no IS NULL AND s.request_id IS NOT NULL);

UPDATE finance_payment_txn s
LEFT JOIN trade_order t ON t.id = s.order_id AND s.biz_type = 'SALES_ORDER'
LEFT JOIN hawk_renewal_order h ON h.id = s.order_id AND s.biz_type = 'HAWK_RENEWAL'
LEFT JOIN trade_order_price_version p ON p.id = s.price_version_id AND p.order_id = s.order_id
SET s.order_no = CASE s.biz_type WHEN 'HAWK_RENEWAL' THEN h.renewal_no ELSE t.order_no END,
    s.price_version_no = COALESCE(s.price_version_no, p.version_no),
    s.updated_at = s.updated_at
WHERE s.order_no IS NULL OR (s.biz_type = 'HAWK_RENEWAL' AND CAST(s.order_no AS BINARY) <> CAST(h.renewal_no AS BINARY))
   OR (s.price_version_no IS NULL AND s.price_version_id IS NOT NULL);

UPDATE finance_receipt s
LEFT JOIN customer_club r1 ON r1.id = s.club_id
SET s.club_code = COALESCE(s.club_code, r1.club_code),
    s.updated_at = s.updated_at
WHERE (s.club_code IS NULL AND s.club_id IS NOT NULL);

UPDATE finance_receipt_allocation s
LEFT JOIN finance_receipt r1 ON r1.id = s.receipt_id
LEFT JOIN finance_receivable r2 ON r2.id = s.receivable_id
SET s.receipt_no = COALESCE(s.receipt_no, r1.receipt_no),
    s.receivable_no = COALESCE(s.receivable_no, r2.receivable_no),
    s.updated_at = s.updated_at
WHERE (s.receipt_no IS NULL AND s.receipt_id IS NOT NULL)
   OR (s.receivable_no IS NULL AND s.receivable_id IS NOT NULL);

UPDATE finance_receipt_attachment s
LEFT JOIN finance_receipt r1 ON r1.id = s.receipt_id
SET s.receipt_no = COALESCE(s.receipt_no, r1.receipt_no),
    s.updated_at = s.updated_at
WHERE (s.receipt_no IS NULL AND s.receipt_id IS NOT NULL);

UPDATE finance_receivable s
LEFT JOIN trade_order r1 ON r1.id = s.order_id
LEFT JOIN customer_club r2 ON r2.id = s.club_id
SET s.order_no = COALESCE(s.order_no, r1.order_no),
    s.club_code = COALESCE(s.club_code, r2.club_code),
    s.updated_at = s.updated_at
WHERE (s.order_no IS NULL AND s.order_id IS NOT NULL)
   OR (s.club_code IS NULL AND s.club_id IS NOT NULL);

UPDATE finance_receivable_part s
LEFT JOIN finance_receivable r1 ON r1.id = s.receivable_id
SET s.receivable_no = COALESCE(s.receivable_no, r1.receivable_no),
    s.updated_at = s.updated_at
WHERE (s.receivable_no IS NULL AND s.receivable_id IS NOT NULL);

UPDATE finance_refund_txn s
JOIN finance_payment_txn p ON p.id = s.payment_txn_id AND p.order_id = s.order_id
LEFT JOIN aftersale_request a ON a.id = s.aftersale_id AND a.order_id = s.order_id
SET s.payment_txn_no = p.txn_no,
    s.order_no = p.order_no,
    s.aftersale_no = COALESCE(s.aftersale_no, a.aftersale_no),
    s.updated_at = s.updated_at
WHERE s.payment_txn_no IS NULL OR s.order_no IS NULL OR CAST(s.order_no AS BINARY) <> CAST(p.order_no AS BINARY)
   OR (s.aftersale_no IS NULL AND s.aftersale_id IS NOT NULL);

UPDATE finance_supplier_invoice s
LEFT JOIN finance_supplier_payable r1 ON r1.id = s.payable_id
LEFT JOIN supply_supplier r2 ON r2.id = s.supplier_id
SET s.payable_no = COALESCE(s.payable_no, r1.payable_no),
    s.supplier_code = COALESCE(s.supplier_code, r2.supplier_code),
    s.updated_at = s.updated_at
WHERE (s.payable_no IS NULL AND s.payable_id IS NOT NULL)
   OR (s.supplier_code IS NULL AND s.supplier_id IS NOT NULL);

UPDATE finance_supplier_payable s
LEFT JOIN supply_supplier r1 ON r1.id = s.supplier_id
LEFT JOIN supply_purchase_receipt r2 ON r2.id = s.purchase_receipt_id
SET s.supplier_code = COALESCE(s.supplier_code, r1.supplier_code),
    s.purchase_receipt_no = COALESCE(s.purchase_receipt_no, r2.receipt_no),
    s.updated_at = s.updated_at
WHERE (s.supplier_code IS NULL AND s.supplier_id IS NOT NULL)
   OR (s.purchase_receipt_no IS NULL AND s.purchase_receipt_id IS NOT NULL);

UPDATE finance_supplier_payment s
LEFT JOIN finance_supplier_payable r1 ON r1.id = s.payable_id
LEFT JOIN supply_supplier r2 ON r2.id = s.supplier_id
SET s.payable_no = COALESCE(s.payable_no, r1.payable_no),
    s.supplier_code = COALESCE(s.supplier_code, r2.supplier_code),
    s.updated_at = s.updated_at
WHERE (s.payable_no IS NULL AND s.payable_id IS NOT NULL)
   OR (s.supplier_code IS NULL AND s.supplier_id IS NOT NULL);

UPDATE finance_supplier_payment_voucher s
LEFT JOIN finance_supplier_payment r1 ON r1.id = s.payment_id
SET s.payment_no = COALESCE(s.payment_no, r1.payment_no),
    s.updated_at = s.updated_at
WHERE (s.payment_no IS NULL AND s.payment_id IS NOT NULL);

UPDATE operations_hot_recommendation s
LEFT JOIN catalog_listing r1 ON r1.id = s.listing_id
SET s.sale_product_no = COALESCE(s.sale_product_no, r1.sale_product_no),
    s.updated_at = s.updated_at
WHERE (s.sale_product_no IS NULL AND s.listing_id IS NOT NULL);

UPDATE operations_user_browse_event s
LEFT JOIN catalog_listing r1 ON r1.id = s.listing_id
SET s.sale_product_no = COALESCE(s.sale_product_no, r1.sale_product_no),
    s.updated_at = s.updated_at
WHERE (s.sale_product_no IS NULL AND s.listing_id IS NOT NULL);

UPDATE supply_delivery_exception s
LEFT JOIN trade_order r1 ON r1.id = s.order_id
SET s.order_no = COALESCE(s.order_no, r1.order_no),
    s.updated_at = s.updated_at
WHERE (s.order_no IS NULL AND s.order_id IS NOT NULL);

UPDATE supply_fulfillment_task s
LEFT JOIN trade_order r1 ON r1.id = s.order_id
SET s.order_no = COALESCE(s.order_no, r1.order_no),
    s.updated_at = s.updated_at
WHERE (s.order_no IS NULL AND s.order_id IS NOT NULL);

UPDATE supply_order_gift_movement s
LEFT JOIN trade_order r1 ON r1.id = s.order_id
LEFT JOIN aftersale_request r2 ON r2.id = s.aftersale_id
LEFT JOIN catalog_sku r3 ON r3.id = s.gift_sku_id
SET s.order_no = COALESCE(s.order_no, r1.order_no),
    s.aftersale_no = COALESCE(s.aftersale_no, r2.aftersale_no),
    s.sku_code = COALESCE(s.sku_code, r3.sku_code),
    s.updated_at = s.updated_at
WHERE (s.order_no IS NULL AND s.order_id IS NOT NULL)
   OR (s.aftersale_no IS NULL AND s.aftersale_id IS NOT NULL)
   OR (s.sku_code IS NULL AND s.gift_sku_id IS NOT NULL);

UPDATE supply_shipment s
LEFT JOIN trade_order r1 ON r1.id = s.order_id
SET s.order_no = COALESCE(s.order_no, r1.order_no),
    s.updated_at = s.updated_at
WHERE (s.order_no IS NULL AND s.order_id IS NOT NULL);

UPDATE support_ticket s
LEFT JOIN trade_order r1 ON r1.id = s.order_id
SET s.order_no = COALESCE(s.order_no, r1.order_no),
    s.updated_at = s.updated_at
WHERE (s.order_no IS NULL AND s.order_id IS NOT NULL);

UPDATE trade_cart_item s
LEFT JOIN identity_user r1 ON r1.id = s.user_id
LEFT JOIN customer_club r2 ON r2.id = s.club_id
LEFT JOIN catalog_listing r3 ON r3.id = s.listing_id
LEFT JOIN catalog_sku r4 ON r4.id = s.sku_id
SET s.user_no = COALESCE(s.user_no, r1.user_no),
    s.club_code = COALESCE(s.club_code, IF(s.club_id = 0, '', r2.club_code)),
    s.sale_product_no = COALESCE(s.sale_product_no, r3.sale_product_no),
    s.sku_code = COALESCE(s.sku_code, r4.sku_code),
    s.updated_at = s.updated_at
WHERE (s.user_no IS NULL AND s.user_id IS NOT NULL)
   OR (s.club_code IS NULL)
   OR (s.sale_product_no IS NULL AND s.listing_id IS NOT NULL)
   OR (s.sku_code IS NULL AND s.sku_id IS NOT NULL);

UPDATE trade_club_order_verification s
LEFT JOIN trade_order r1 ON r1.id = s.order_id
LEFT JOIN customer_club r2 ON r2.id = s.club_id
LEFT JOIN identity_user r3 ON r3.id = s.buyer_id
SET s.order_no = COALESCE(s.order_no, r1.order_no),
    s.club_code = COALESCE(s.club_code, r2.club_code),
    s.buyer_no = COALESCE(s.buyer_no, r3.user_no),
    s.updated_at = s.updated_at
WHERE (s.order_no IS NULL AND s.order_id IS NOT NULL)
   OR (s.club_code IS NULL AND s.club_id IS NOT NULL)
   OR (s.buyer_no IS NULL AND s.buyer_id IS NOT NULL);

UPDATE trade_delivery_acceptance s
LEFT JOIN trade_order r1 ON r1.id = s.order_id
LEFT JOIN supply_shipment r2 ON r2.id = s.shipment_id
SET s.order_no = COALESCE(s.order_no, r1.order_no),
    s.shipment_no = COALESCE(s.shipment_no, r2.shipment_no),
    s.updated_at = s.updated_at
WHERE (s.order_no IS NULL AND s.order_id IS NOT NULL)
   OR (s.shipment_no IS NULL AND s.shipment_id IS NOT NULL);

UPDATE trade_order s
LEFT JOIN identity_user r1 ON r1.id = s.user_id
LEFT JOIN customer_club r2 ON r2.id = s.club_id
LEFT JOIN trade_policy_version r3 ON r3.id = s.policy_version_id
LEFT JOIN trade_order_price_version r4 ON r4.id = s.current_price_version_id AND r4.order_id = s.id
SET s.user_no = COALESCE(s.user_no, r1.user_no),
    s.club_code = COALESCE(s.club_code, r2.club_code),
    s.policy_version = COALESCE(s.policy_version, r3.policy_version),
    s.current_price_version_no = COALESCE(s.current_price_version_no, r4.version_no),
    s.updated_at = s.updated_at
WHERE (s.user_no IS NULL AND s.user_id IS NOT NULL)
   OR (s.club_code IS NULL AND s.club_id IS NOT NULL)
   OR (s.policy_version IS NULL AND s.policy_version_id IS NOT NULL)
   OR (s.current_price_version_no IS NULL AND s.current_price_version_id IS NOT NULL);

UPDATE trade_order_address_snapshot s
LEFT JOIN trade_order r1 ON r1.id = s.order_id
SET s.order_no = COALESCE(s.order_no, r1.order_no),
    s.updated_at = s.updated_at
WHERE (s.order_no IS NULL AND s.order_id IS NOT NULL);

UPDATE trade_order_gift s
LEFT JOIN trade_order r1 ON r1.id = s.order_id
LEFT JOIN catalog_promo_gift_rule r2 ON r2.id = s.promo_rule_id
LEFT JOIN catalog_sku r3 ON r3.id = s.gift_sku_id
SET s.order_no = COALESCE(s.order_no, r1.order_no),
    s.rule_no = COALESCE(s.rule_no, r2.rule_no),
    s.sku_code = COALESCE(s.sku_code, r3.sku_code),
    s.updated_at = s.updated_at
WHERE (s.order_no IS NULL AND s.order_id IS NOT NULL)
   OR (s.rule_no IS NULL AND s.promo_rule_id IS NOT NULL)
   OR (s.sku_code IS NULL AND s.gift_sku_id IS NOT NULL);

UPDATE trade_order_item s
LEFT JOIN trade_order r1 ON r1.id = s.order_id
LEFT JOIN catalog_listing r2 ON r2.id = s.listing_id
LEFT JOIN catalog_spu r3 ON r3.id = s.spu_id
LEFT JOIN catalog_sku r4 ON r4.id = s.sku_id
SET s.order_no = COALESCE(s.order_no, r1.order_no),
    s.sale_product_no = COALESCE(s.sale_product_no, r2.sale_product_no),
    s.product_code = COALESCE(s.product_code, r3.code),
    s.sku_code = COALESCE(s.sku_code, r4.sku_code),
    s.updated_at = s.updated_at
WHERE (s.order_no IS NULL AND s.order_id IS NOT NULL)
   OR (s.sale_product_no IS NULL AND s.listing_id IS NOT NULL)
   OR (s.product_code IS NULL AND s.spu_id IS NOT NULL)
   OR (s.sku_code IS NULL AND s.sku_id IS NOT NULL);

UPDATE trade_order_price_version s
LEFT JOIN trade_order r1 ON r1.id = s.order_id
LEFT JOIN catalog_cash_discount_rule r2 ON r2.id = s.sales_rule_id
SET s.order_no = COALESCE(s.order_no, r1.order_no),
    s.sales_rule_code = COALESCE(s.sales_rule_code, r2.rule_code),
    s.updated_at = s.updated_at
WHERE (s.order_no IS NULL AND s.order_id IS NOT NULL)
   OR (s.sales_rule_code IS NULL AND s.sales_rule_id IS NOT NULL);

UPDATE trade_order_status_log s
LEFT JOIN trade_order r1 ON r1.id = s.order_id
SET s.order_no = COALESCE(s.order_no, r1.order_no),
    s.updated_at = s.updated_at
WHERE (s.order_no IS NULL AND s.order_id IS NOT NULL);

-- 替换索引与必填约束，保留原唯一性。个人采购按空串参与联合去重。

ALTER TABLE aftersale_event
    DROP INDEX idx_afs_event_req,
    MODIFY COLUMN aftersale_no VARCHAR(32) NOT NULL COMMENT '售后单号，逻辑关联 aftersale_request.aftersale_no',
    ADD KEY idx_afs_event_req (aftersale_no, id),
    DROP COLUMN aftersale_id;

ALTER TABLE aftersale_evidence
    DROP INDEX idx_afs_evid_req,
    MODIFY COLUMN aftersale_no VARCHAR(32) NOT NULL COMMENT '售后单号，逻辑关联 aftersale_request.aftersale_no',
    ADD KEY idx_afs_evid_req (aftersale_no, stage),
    DROP COLUMN aftersale_id;

ALTER TABLE aftersale_request
    DROP INDEX idx_aftersale_order,
    DROP INDEX idx_aftersale_user,
    MODIFY COLUMN order_no VARCHAR(32) NOT NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no',
    MODIFY COLUMN user_no VARCHAR(32) NOT NULL COMMENT '用户编号，逻辑关联 identity_user.user_no',
    MODIFY COLUMN club_code VARCHAR(64) NULL COMMENT '俱乐部编码，逻辑关联 customer_club.club_code',
    ADD KEY idx_aftersale_order (order_no, status, id),
    ADD KEY idx_aftersale_user (user_no, status, id),
    DROP COLUMN order_id,
    DROP COLUMN user_id,
    DROP COLUMN club_id;

ALTER TABLE aftersale_request_item
    DROP INDEX idx_afs_item_req,
    MODIFY COLUMN aftersale_no VARCHAR(32) NOT NULL COMMENT '售后单号，逻辑关联 aftersale_request.aftersale_no',
    MODIFY COLUMN shipment_no VARCHAR(32) NULL COMMENT '发货单号，逻辑关联 supply_shipment.shipment_no',
    MODIFY COLUMN sku_code VARCHAR(64) NOT NULL COMMENT '规格编码，逻辑关联 catalog_sku.sku_code',
    DROP COLUMN aftersale_id,
    DROP COLUMN shipment_id,
    DROP COLUMN sku_id;

ALTER TABLE catalog_category
    DROP INDEX idx_category_parent,
    MODIFY COLUMN parent_code VARCHAR(64) NULL COMMENT '上级品类编码，逻辑关联 catalog_category.code',
    ADD KEY idx_category_parent (deleted, parent_code, sort_order, id),
    DROP COLUMN parent_id;

ALTER TABLE catalog_listing
    DROP INDEX idx_listing_spu,
    MODIFY COLUMN sku_code VARCHAR(64) NOT NULL COMMENT 'SKU 编码，逻辑关联 catalog_sku.sku_code',
    MODIFY COLUMN product_code VARCHAR(64) NOT NULL COMMENT '商品编码，逻辑关联 catalog_spu.code',
    DROP COLUMN sku_id,
    DROP COLUMN spu_id;

ALTER TABLE catalog_listing_image
    DROP INDEX idx_listing_img_lid,
    MODIFY COLUMN sale_product_no VARCHAR(40) NOT NULL COMMENT '关联货架业务编号，逻辑关联 catalog_listing.sale_product_no',
    ADD KEY idx_listing_img_lid (sale_product_no, sort_order),
    DROP COLUMN listing_id;

ALTER TABLE catalog_product_attribute
    DROP INDEX idx_prod_attr_spu,
    MODIFY COLUMN product_code VARCHAR(64) NOT NULL COMMENT '商品编码，逻辑关联 catalog_spu.code',
    ADD KEY idx_prod_attr_spu (product_code, sort_order),
    DROP COLUMN spu_id;

ALTER TABLE catalog_promo_gift_rule
    DROP INDEX idx_promo_gift_sku,
    MODIFY COLUMN trigger_sku_code VARCHAR(64) NULL COMMENT '原触发商品规格编码，逻辑关联 catalog_sku.sku_code',
    MODIFY COLUMN gift_sku_code VARCHAR(64) NULL COMMENT '原赠品规格编码，逻辑关联 catalog_sku.sku_code',
    ADD KEY idx_catalog_promo_gift_rule_trigger_sku_code (trigger_sku_code),
    ADD KEY idx_catalog_promo_gift_rule_gift_sku_code (gift_sku_code),
    ADD KEY idx_promo_gift_sku (enabled, trigger_sku_code, valid_from),
    DROP COLUMN trigger_sku_id,
    DROP COLUMN gift_sku_id;

ALTER TABLE catalog_sku
    DROP INDEX idx_sku_spu,
    MODIFY COLUMN product_code VARCHAR(64) NOT NULL COMMENT '商品编码，逻辑关联 catalog_spu.code',
    ADD KEY idx_sku_spu (product_code, status, id),
    DROP COLUMN spu_id;

ALTER TABLE catalog_spu
    DROP INDEX idx_spu_category,
    DROP INDEX idx_spu_supplier,
    MODIFY COLUMN category_code VARCHAR(64) NOT NULL COMMENT '品类编码，逻辑关联 catalog_category.code',
    MODIFY COLUMN supplier_code VARCHAR(64) NULL COMMENT '供应商编码，逻辑关联 supply_supplier.supplier_code',
    ADD KEY idx_spu_category (deleted, category_code, id),
    ADD KEY idx_spu_supplier (deleted, supplier_code, id),
    DROP COLUMN category_id,
    DROP COLUMN supplier_id;

ALTER TABLE contract_order_agreement
    DROP INDEX idx_contract_club,
    DROP INDEX uk_contract_order_agreement_order_id,
    MODIFY COLUMN order_no VARCHAR(32) NOT NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no',
    MODIFY COLUMN club_code VARCHAR(64) NOT NULL COMMENT '俱乐部编码，逻辑关联 customer_club.club_code',
    MODIFY COLUMN template_code VARCHAR(64) NOT NULL COMMENT '合同模板编码，逻辑关联 contract_template_version.template_code',
    MODIFY COLUMN template_version_no INT NOT NULL COMMENT '签约模板版本，与模板编码共同定位版本，逻辑关联 contract_template_version.version_no',
    MODIFY COLUMN signer_user_no VARCHAR(32) NULL COMMENT '签署用户编号，逻辑关联 identity_user.user_no',
    ADD KEY idx_contract_club (club_code, status, id),
    DROP COLUMN order_id,
    DROP COLUMN club_id,
    DROP COLUMN template_version_id,
    DROP COLUMN signer_user_id;

ALTER TABLE credit_account
    DROP INDEX uk_credit_account_club_id,
    MODIFY COLUMN club_code VARCHAR(64) NOT NULL COMMENT '俱乐部编码，逻辑关联 customer_club.club_code',
    DROP COLUMN club_id;

ALTER TABLE credit_movement
    MODIFY COLUMN order_no VARCHAR(32) NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no',
    DROP COLUMN order_id;

ALTER TABLE credit_repayment_reminder
    DROP INDEX idx_credit_remind_club,
    DROP INDEX uk_credit_remind_dedup,
    MODIFY COLUMN club_code VARCHAR(64) NOT NULL COMMENT '俱乐部编码，逻辑关联 customer_club.club_code',
    MODIFY COLUMN order_no VARCHAR(32) NOT NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no',
    ADD KEY idx_credit_remind_club (club_code, due_date),
    ADD UNIQUE KEY uk_credit_remind_dedup (order_no, remind_node),
    DROP COLUMN club_id,
    DROP COLUMN order_id;

ALTER TABLE credit_reservation
    DROP INDEX uk_credit_reservation_order_id,
    MODIFY COLUMN order_no VARCHAR(32) NOT NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no',
    DROP COLUMN order_id;

ALTER TABLE customer_club_order_access_grant
    DROP INDEX idx_club_grant_order,
    DROP INDEX idx_club_grant_user,
    MODIFY COLUMN order_no VARCHAR(32) NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no',
    MODIFY COLUMN club_code VARCHAR(64) NOT NULL COMMENT '授权俱乐部编码，逻辑关联 customer_club.club_code',
    MODIFY COLUMN grantee_user_no VARCHAR(32) NOT NULL COMMENT '被授权用户编号，逻辑关联 identity_user.user_no',
    ADD KEY idx_customer_club_order_access_grant_club_code (club_code),
    ADD KEY idx_customer_club_order_access_grant_grantee_user_no (grantee_user_no),
    ADD KEY idx_club_grant_order (order_no, status),
    ADD KEY idx_club_grant_user (grantee_user_no, club_code, status),
    DROP COLUMN order_id,
    DROP COLUMN club_id,
    DROP COLUMN grantee_user_id;

ALTER TABLE finance_after_sale_adjustment
    DROP INDEX idx_afs_adj_afs,
    DROP INDEX idx_afs_adj_order,
    MODIFY COLUMN aftersale_no VARCHAR(32) NOT NULL COMMENT '售后单号，逻辑关联 aftersale_request.aftersale_no',
    MODIFY COLUMN order_no VARCHAR(32) NOT NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no',
    MODIFY COLUMN receivable_no VARCHAR(32) NULL COMMENT '应收单号，逻辑关联 finance_receivable.receivable_no',
    MODIFY COLUMN refund_no VARCHAR(32) NULL COMMENT '退款单号，逻辑关联 finance_refund_txn.refund_no',
    DROP COLUMN aftersale_id,
    DROP COLUMN order_id,
    DROP COLUMN receivable_id,
    DROP COLUMN refund_txn_id;

ALTER TABLE finance_invoice_document
    ADD CONSTRAINT chk_issued_invoice_number CHECK (CHAR_LENGTH(TRIM(invoice_no)) > 0
        AND OCTET_LENGTH(TRIM(invoice_no)) = OCTET_LENGTH(invoice_no)),
    DROP INDEX idx_inv_doc_req,
    MODIFY COLUMN request_no VARCHAR(32) NOT NULL COMMENT '开票申请单号，逻辑关联 finance_invoice_request.request_no',
    MODIFY COLUMN red_for_invoice_no VARCHAR(64) NULL COMMENT '被红冲的蓝字发票号，逻辑关联 finance_invoice_document.invoice_no',
    DROP COLUMN request_id,
    DROP COLUMN red_for_doc_id;

ALTER TABLE finance_invoice_document_order
    DROP INDEX idx_inv_doc_ord_doc,
    DROP INDEX idx_inv_doc_ord_order,
    MODIFY COLUMN invoice_no VARCHAR(64) NOT NULL COMMENT '发票号码，逻辑关联 finance_invoice_document.invoice_no',
    MODIFY COLUMN order_no VARCHAR(32) NOT NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no',
    DROP COLUMN document_id,
    DROP COLUMN order_id;

ALTER TABLE finance_invoice_file_version
    DROP INDEX idx_inv_file_doc,
    MODIFY COLUMN invoice_no VARCHAR(64) NOT NULL COMMENT '发票号码，逻辑关联 finance_invoice_document.invoice_no',
    ADD KEY idx_inv_file_doc (invoice_no, is_current),
    DROP COLUMN document_id;

ALTER TABLE finance_invoice_order
    DROP INDEX idx_inv_ord_order,
    DROP INDEX uk_inv_req_ord,
    MODIFY COLUMN request_no VARCHAR(32) NOT NULL COMMENT '开票申请单号，逻辑关联 finance_invoice_request.request_no',
    MODIFY COLUMN order_no VARCHAR(32) NOT NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no',
    ADD UNIQUE KEY uk_inv_req_ord (request_no, order_no),
    DROP COLUMN request_id,
    DROP COLUMN order_id;

ALTER TABLE finance_invoice_request
    DROP INDEX idx_inv_req_club,
    DROP INDEX idx_inv_req_user,
    MODIFY COLUMN user_no VARCHAR(32) NOT NULL COMMENT '用户编号，逻辑关联 identity_user.user_no',
    MODIFY COLUMN club_code VARCHAR(64) NULL COMMENT '俱乐部编码，逻辑关联 customer_club.club_code',
    ADD KEY idx_inv_req_club (club_code, status, id),
    ADD KEY idx_inv_req_user (user_no, status, id),
    DROP COLUMN user_id,
    DROP COLUMN club_id;

ALTER TABLE finance_invoice_request_event
    DROP INDEX idx_inv_req_ev_req,
    MODIFY COLUMN request_no VARCHAR(32) NOT NULL COMMENT '开票申请单号，逻辑关联 finance_invoice_request.request_no',
    ADD KEY idx_inv_req_ev_req (request_no, id),
    DROP COLUMN request_id;

ALTER TABLE finance_payment_txn
    DROP INDEX idx_pay_order,
    MODIFY COLUMN order_no VARCHAR(32) NOT NULL COMMENT '业务单号，SALES_ORDER 关联 trade_order.order_no，HAWK_RENEWAL 关联 hawk_renewal_order.renewal_no',
    MODIFY COLUMN price_version_no INT NULL COMMENT '支付绑定的报价序号，与订单号共同定位报价，逻辑关联 trade_order_price_version.version_no',
    ADD KEY idx_pay_order (biz_type, order_no, status),
    DROP COLUMN order_id,
    DROP COLUMN price_version_id;

ALTER TABLE finance_receipt
    DROP INDEX idx_receipt_club,
    MODIFY COLUMN club_code VARCHAR(64) NULL COMMENT '俱乐部编码，逻辑关联 customer_club.club_code',
    ADD KEY idx_receipt_club (club_code, received_at),
    DROP COLUMN club_id;

ALTER TABLE finance_receipt_allocation
    DROP INDEX idx_alloc_receipt,
    DROP INDEX idx_alloc_recv,
    MODIFY COLUMN receipt_no VARCHAR(32) NOT NULL COMMENT '收款单号，逻辑关联 finance_receipt.receipt_no',
    MODIFY COLUMN receivable_no VARCHAR(32) NOT NULL COMMENT '应收单号，逻辑关联 finance_receivable.receivable_no',
    DROP COLUMN receipt_id,
    DROP COLUMN receivable_id;

ALTER TABLE finance_receipt_attachment
    DROP INDEX idx_rcpt_attach_rcpt,
    MODIFY COLUMN receipt_no VARCHAR(32) NOT NULL COMMENT '收款单号，逻辑关联 finance_receipt.receipt_no',
    DROP COLUMN receipt_id;

ALTER TABLE finance_receivable
    DROP INDEX idx_receivable_club,
    DROP INDEX uk_finance_receivable_order_id,
    MODIFY COLUMN order_no VARCHAR(32) NOT NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no',
    MODIFY COLUMN club_code VARCHAR(64) NULL COMMENT '俱乐部编码，逻辑关联 customer_club.club_code',
    ADD KEY idx_receivable_club (club_code, status, due_date),
    DROP COLUMN order_id,
    DROP COLUMN club_id;

ALTER TABLE finance_receivable_part
    DROP INDEX idx_recv_part_recv,
    MODIFY COLUMN receivable_no VARCHAR(32) NOT NULL COMMENT '应收单号，逻辑关联 finance_receivable.receivable_no',
    ADD KEY idx_recv_part_recv (receivable_no, due_date),
    DROP COLUMN receivable_id;

ALTER TABLE finance_refund_txn
    DROP INDEX idx_refund_order,
    MODIFY COLUMN payment_txn_no VARCHAR(32) NOT NULL COMMENT '商户支付流水号，逻辑关联 finance_payment_txn.txn_no',
    MODIFY COLUMN order_no VARCHAR(32) NOT NULL COMMENT '原支付业务单号，按 payment_txn_no 关联的支付类型区分销售订单与鹰眼续约',
    MODIFY COLUMN aftersale_no VARCHAR(32) NULL COMMENT '售后单号，逻辑关联 aftersale_request.aftersale_no',
    ADD KEY idx_refund_order (order_no, status),
    DROP COLUMN payment_txn_id,
    DROP COLUMN order_id,
    DROP COLUMN aftersale_id;

ALTER TABLE finance_supplier_invoice
    ADD UNIQUE KEY uk_finance_supplier_invoice_invoice_no (invoice_no),
    ADD CONSTRAINT chk_supplier_invoice_number CHECK (CHAR_LENGTH(TRIM(invoice_no)) > 0
        AND OCTET_LENGTH(TRIM(invoice_no)) = OCTET_LENGTH(invoice_no)),
    DROP INDEX idx_sup_inv_payable,
    MODIFY COLUMN payable_no VARCHAR(32) NOT NULL COMMENT '应付单号，逻辑关联 finance_supplier_payable.payable_no',
    MODIFY COLUMN supplier_code VARCHAR(64) NOT NULL COMMENT '供应商编码，逻辑关联 supply_supplier.supplier_code',
    DROP COLUMN payable_id,
    DROP COLUMN supplier_id;

ALTER TABLE finance_supplier_payable
    DROP INDEX idx_payable_supplier,
    MODIFY COLUMN supplier_code VARCHAR(64) NOT NULL COMMENT '供应商编码，逻辑关联 supply_supplier.supplier_code',
    MODIFY COLUMN purchase_receipt_no VARCHAR(32) NULL COMMENT '采购验收单号，逻辑关联 supply_purchase_receipt.receipt_no',
    ADD KEY idx_payable_supplier (supplier_code, status, id),
    DROP COLUMN supplier_id,
    DROP COLUMN purchase_receipt_id;

ALTER TABLE finance_supplier_payment
    DROP INDEX idx_sup_pay_payable,
    MODIFY COLUMN payable_no VARCHAR(32) NOT NULL COMMENT '应付单号，逻辑关联 finance_supplier_payable.payable_no',
    MODIFY COLUMN supplier_code VARCHAR(64) NOT NULL COMMENT '供应商编码，逻辑关联 supply_supplier.supplier_code',
    DROP COLUMN payable_id,
    DROP COLUMN supplier_id;

ALTER TABLE finance_supplier_payment_voucher
    DROP INDEX idx_sup_voucher_pay,
    MODIFY COLUMN payment_no VARCHAR(32) NOT NULL COMMENT '供应商付款单号，逻辑关联 finance_supplier_payment.payment_no',
    DROP COLUMN payment_id;

ALTER TABLE operations_hot_recommendation
    MODIFY COLUMN sale_product_no VARCHAR(40) NOT NULL COMMENT '在售商品编号，逻辑关联 catalog_listing.sale_product_no',
    DROP COLUMN listing_id;

ALTER TABLE operations_user_browse_event
    MODIFY COLUMN sale_product_no VARCHAR(40) NULL COMMENT '在售商品编号，逻辑关联 catalog_listing.sale_product_no',
    DROP COLUMN listing_id;

ALTER TABLE supply_delivery_exception
    DROP INDEX idx_deliv_exc_order,
    MODIFY COLUMN order_no VARCHAR(32) NOT NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no',
    ADD KEY idx_deliv_exc_order (order_no, status),
    DROP COLUMN order_id;

ALTER TABLE supply_fulfillment_task
    DROP INDEX idx_fulfill_order,
    MODIFY COLUMN order_no VARCHAR(32) NOT NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no',
    DROP COLUMN order_id;

ALTER TABLE supply_order_gift_movement
    DROP INDEX idx_gift_move_order,
    MODIFY COLUMN order_no VARCHAR(32) NOT NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no',
    MODIFY COLUMN aftersale_no VARCHAR(32) NULL COMMENT '售后单号，逻辑关联 aftersale_request.aftersale_no',
    MODIFY COLUMN sku_code VARCHAR(64) NOT NULL COMMENT '赠品规格编码，逻辑关联 catalog_sku.sku_code',
    ADD KEY idx_gift_move_order (order_no, direction),
    DROP COLUMN order_id,
    DROP COLUMN aftersale_id,
    DROP COLUMN gift_sku_id;

ALTER TABLE supply_shipment
    DROP INDEX idx_shipment_order,
    MODIFY COLUMN order_no VARCHAR(32) NOT NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no',
    ADD KEY idx_shipment_order (order_no, status),
    DROP COLUMN order_id;

ALTER TABLE support_ticket
    MODIFY COLUMN order_no VARCHAR(32) NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no',
    DROP COLUMN order_id;

ALTER TABLE trade_cart_item
    DROP INDEX uk_cart_user_club_sku,
    MODIFY COLUMN user_no VARCHAR(32) NOT NULL COMMENT '用户编号，逻辑关联 identity_user.user_no',
    MODIFY COLUMN club_code VARCHAR(64) NOT NULL DEFAULT '' COMMENT '采购俱乐部编码，个人采购用空串，逻辑关联 customer_club.club_code',
    MODIFY COLUMN sale_product_no VARCHAR(40) NOT NULL COMMENT '在售商品编号，逻辑关联 catalog_listing.sale_product_no',
    MODIFY COLUMN sku_code VARCHAR(64) NOT NULL COMMENT '规格编码，逻辑关联 catalog_sku.sku_code',
    ADD UNIQUE KEY uk_cart_user_club_sku (user_no, club_code, sku_code),
    DROP COLUMN user_id,
    DROP COLUMN club_id,
    DROP COLUMN listing_id,
    DROP COLUMN sku_id;

ALTER TABLE trade_club_order_verification
    DROP INDEX idx_club_verify_club,
    MODIFY COLUMN order_no VARCHAR(32) NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no',
    MODIFY COLUMN club_code VARCHAR(64) NOT NULL COMMENT '俱乐部编码，逻辑关联 customer_club.club_code',
    MODIFY COLUMN buyer_no VARCHAR(32) NULL COMMENT '下单用户编号，逻辑关联 identity_user.user_no',
    ADD KEY idx_club_verify_club (club_code, status),
    DROP COLUMN order_id,
    DROP COLUMN club_id,
    DROP COLUMN buyer_id;

ALTER TABLE trade_delivery_acceptance
    DROP INDEX idx_accept_order,
    DROP INDEX uk_accept_shipment,
    MODIFY COLUMN order_no VARCHAR(32) NOT NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no',
    MODIFY COLUMN shipment_no VARCHAR(32) NOT NULL COMMENT '发货单号，逻辑关联 supply_shipment.shipment_no',
    DROP COLUMN order_id,
    DROP COLUMN shipment_id;

ALTER TABLE trade_order
    DROP INDEX idx_order_club,
    DROP INDEX idx_order_user,
    MODIFY COLUMN user_no VARCHAR(32) NOT NULL COMMENT '下单用户编号，逻辑关联 identity_user.user_no',
    MODIFY COLUMN club_code VARCHAR(64) NULL COMMENT '采购俱乐部编码，个人订单为空，逻辑关联 customer_club.club_code',
    MODIFY COLUMN policy_version VARCHAR(32) NULL COMMENT '成交交易策略版本，逻辑关联 trade_policy_version.policy_version',
    MODIFY COLUMN current_price_version_no INT NULL COMMENT '当前报价序号，与订单号共同定位报价，逻辑关联 trade_order_price_version.version_no',
    ADD KEY idx_order_club (club_code, status, id),
    ADD KEY idx_order_user (user_no, status, id),
    DROP COLUMN user_id,
    DROP COLUMN club_id,
    DROP COLUMN policy_version_id,
    DROP COLUMN current_price_version_id;

ALTER TABLE trade_order_address_snapshot
    DROP INDEX uk_trade_order_address_snapshot_order_id,
    MODIFY COLUMN order_no VARCHAR(32) NOT NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no',
    DROP COLUMN order_id;

ALTER TABLE trade_order_gift
    DROP INDEX idx_order_gift_order,
    MODIFY COLUMN order_no VARCHAR(32) NOT NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no',
    MODIFY COLUMN rule_no VARCHAR(64) NOT NULL COMMENT '成交时的买赠规则业务编号，逻辑关联 catalog_promo_gift_rule.rule_no',
    MODIFY COLUMN sku_code VARCHAR(64) NOT NULL COMMENT '成交时的赠品SKU业务编码，逻辑关联 catalog_sku.sku_code',
    DROP COLUMN order_id,
    DROP COLUMN promo_rule_id,
    DROP COLUMN gift_sku_id;

ALTER TABLE trade_order_item
    DROP INDEX idx_order_item_order,
    DROP INDEX idx_order_item_sku,
    MODIFY COLUMN order_no VARCHAR(32) NOT NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no',
    MODIFY COLUMN sale_product_no VARCHAR(40) NOT NULL COMMENT '成交时的在售商品业务编号，逻辑关联 catalog_listing.sale_product_no',
    MODIFY COLUMN product_code VARCHAR(64) NOT NULL COMMENT '成交时的商品业务编码，逻辑关联 catalog_spu.code',
    MODIFY COLUMN sku_code VARCHAR(64) NOT NULL COMMENT '成交时的SKU业务编码，逻辑关联 catalog_sku.sku_code',
    DROP COLUMN order_id,
    DROP COLUMN listing_id,
    DROP COLUMN spu_id,
    DROP COLUMN sku_id;

ALTER TABLE trade_order_price_version
    DROP INDEX uk_price_ver_ord_no,
    MODIFY COLUMN order_no VARCHAR(32) NOT NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no',
    MODIFY COLUMN sales_rule_code VARCHAR(64) NULL COMMENT '调价规则编码，逻辑关联 catalog_cash_discount_rule.rule_code',
    DROP COLUMN order_id,
    DROP COLUMN sales_rule_id;

ALTER TABLE trade_order_status_log
    DROP INDEX idx_order_log_order,
    MODIFY COLUMN order_no VARCHAR(32) NOT NULL COMMENT '销售订单号，逻辑关联 trade_order.order_no',
    ADD KEY idx_order_log_order (order_no, id),
    DROP COLUMN order_id;
