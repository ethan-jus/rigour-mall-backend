# 09 · 财务资金、供应商应付与开票域（`mall-finance` · `finance_*`）

基于 1207 后台原型（`receivable-vouchers.js`、`supplier-invoices.js`、`invoice-uploads.js`）与小程序原型（`order-invoice.js`）重构，**重点纠偏 12月11日旧 HTML 完全缺失「供应商应付账款、供应商付款凭证与进项发票」的严重遗漏**。

## 1. 核心设计要点

- **在线支付幂等防重**：`finance_payment_txn` 绑定订单号与报价版本（`price_version_id`），渠道流水号唯一防重；旧价/关单后/重复扣款留痕交财务核对与原路退回。
- **客户应收与核销**：`finance_receivable` 与 `finance_receivable_part`（分批到期）记录应收；`finance_receipt` + `finance_receipt_allocation` 记录线下/线上收款及逐单核销，支持全额冲回留痕。
- **补齐供应商应付闭环（1207 原型 16 供应商账款）**：`finance_supplier_payable`（应付主单）+ `finance_supplier_payment`（分批/全额付款）+ `finance_supplier_payment_voucher`（付款凭证）+ `finance_supplier_invoice`（进项发票原件）。
- **销项发票管理（1207 原型 17/18 待开票/已开票）**：支持同一俱乐部多单合开，逐单锁定可开余额（订单已完成 + 财务确认全额收款 + 可开余额充足）。

## 2. 分域 ER 图（16 张表）

```mermaid
erDiagram
    finance_receivable ||--o{ finance_receivable_part : "分批到期明细"
    finance_receivable ||--o{ finance_receipt_allocation : "核销分配"
    finance_receipt ||--o{ finance_receipt_allocation : "收款分配到应收"
    finance_receipt ||--o{ finance_receipt_attachment : "收款凭证附件"
    finance_supplier_payable ||--o{ finance_supplier_payment : "供应商付款记录"
    finance_supplier_payment ||--o{ finance_supplier_payment_voucher : "付款凭证附件"
    finance_supplier_payable ||--o{ finance_supplier_invoice : "供应商进项发票"
    finance_invoice_request ||--o{ finance_invoice_order : "申请关联订单"
    finance_invoice_request ||--o{ finance_invoice_document : "开具蓝字/红字票"
    finance_invoice_document ||--o{ finance_invoice_document_order : "票额逐单分摊"
    finance_invoice_document ||--o{ finance_invoice_file_version : "发票原件版本"

    finance_payment_txn {
        bigint id PK
        varchar txn_no UK
        varchar biz_type
        bigint order_id
        bigint price_version_id
        varchar channel
        varchar channel_txn_no UK
        decimal amount
        varchar status
        datetime paid_at
        bigint version
    }

    finance_receivable {
        bigint id PK
        varchar receivable_no UK
        bigint order_id UK
        bigint club_id
        decimal receivable_amount
        decimal adjusted_amount
        decimal received_amount
        date due_date
        varchar status
        bigint version
    }

    finance_receivable_part {
        bigint id PK
        bigint receivable_id FK
        bigint acceptance_id
        decimal part_amount
        decimal paid_amount
        date due_date
        varchar status
    }

    finance_receipt {
        bigint id PK
        varchar receipt_no UK
        bigint club_id
        varchar pay_channel
        varchar bank_serial_no
        decimal amount
        decimal unallocated_amount
        varchar status
        datetime received_at
        bigint version
    }

    finance_receipt_allocation {
        bigint id PK
        bigint receipt_id FK
        bigint receivable_id FK
        decimal allocated_amount
        varchar alloc_type
        bigint reversed_from_id
        datetime allocated_at
    }

    finance_receipt_attachment {
        bigint id PK
        bigint receipt_id FK
        varchar file_name
        varchar file_key
        datetime created_at
    }

    finance_after_sale_adjustment {
        bigint id PK
        bigint aftersale_id
        bigint order_id
        bigint receivable_id
        varchar adjust_type
        decimal amount
        varchar refund_txn_no
        varchar status
        datetime processed_at
    }

    finance_supplier_payable {
        bigint id PK
        varchar payable_no UK
        bigint supplier_id
        bigint purchase_receipt_id
        decimal payable_amount
        decimal paid_amount
        date due_date
        varchar status
        bigint version
    }

    finance_supplier_payment {
        bigint id PK
        varchar payment_no UK
        bigint payable_id FK
        bigint supplier_id
        decimal amount
        varchar bank_serial_no
        bigint operator_id
        datetime paid_at
    }

    finance_supplier_payment_voucher {
        bigint id PK
        bigint payment_id FK
        varchar file_name
        varchar file_key
        datetime created_at
    }

    finance_supplier_invoice {
        bigint id PK
        bigint payable_id FK
        bigint supplier_id
        varchar invoice_no
        decimal invoice_amount
        varchar file_key
        varchar status
        datetime uploaded_at
    }

    finance_invoice_request {
        bigint id PK
        varchar request_no UK
        bigint user_id
        bigint club_id
        varchar invoice_type
        varchar title
        varchar tax_no
        varchar receive_email
        decimal total_amount
        varchar status
        bigint version
    }

    finance_invoice_order {
        bigint id PK
        bigint request_id FK
        bigint order_id
        decimal applied_amount
    }

    finance_invoice_document {
        bigint id PK
        bigint request_id FK
        varchar doc_type
        varchar invoice_no UK
        decimal amount
        bigint red_for_doc_id
        varchar status
        datetime issued_at
    }

    finance_invoice_document_order {
        bigint id PK
        bigint document_id FK
        bigint order_id
        decimal allocated_amount
    }

    finance_invoice_file_version {
        bigint id PK
        bigint document_id FK
        int version_no
        varchar file_name
        varchar file_key
        tinyint is_current
        datetime uploaded_at
    }
```

## 3. 关键索引与删除策略（全为策略 A：财务票据严禁删除）

- `finance_payment_txn`：`uk_pay_txn_no (txn_no)`、`uk_pay_channel_no (channel, channel_txn_no)`、`idx_pay_order (order_id, status)`。
- `finance_receivable`：`uk_receivable_order (order_id)`、`idx_receivable_club (club_id, status, due_date)`。
- `finance_supplier_payable`：`uk_payable_no (payable_no)`、`idx_payable_supplier (supplier_id, status, id)`。
- `finance_invoice_request`：`uk_inv_req_no (request_no)`、`idx_inv_req_club (club_id, status, id)`。
