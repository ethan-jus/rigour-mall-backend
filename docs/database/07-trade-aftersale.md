# 07 · 交易订单与商品售后域（`mall-trade` + `mall-aftersale`）

基于 1207 双端原型（`order-detail.js`、`sales-privilege.js`、`warehouse-aftersales.js`、`aftersales-completion.js`、`order-aftersale.js`）重构。

## 1. 核心设计要点

- **报价版本与改价闭环**：`trade_order_price_version` 冻结每次报价与销售特权调价的规则、操作人、折扣与应付金额；现金支付必须绑定当前有效报价版本，改价前须先核查关闭旧支付单。
- **独立快照防篡改**：收货地址（`trade_order_address_snapshot`）、商品明细价格与箱规（`trade_order_item`）、赠品（`trade_order_gift`）均在下单时冻结快照，不随主档后续变更漂移。
- **补齐提醒发货记录**：`trade_order` 记录 `last_reminded_at`（或独立节流），支持小程序「提醒发货」功能。
- **售后与履约解耦**：客户自主申请与销售后台代办统一进入 `aftersale_request`，剩余可退换量 = 有效签收量 - 办理中占用 - 已结案处理量。

## 2. 分域 ER 图（15 张表）

```mermaid
erDiagram
    trade_order ||--o{ trade_order_item : "订单商品快照"
    trade_order ||--|| trade_order_address_snapshot : "收货地址快照"
    trade_order ||--o{ trade_order_price_version : "报价与销售改价版本"
    trade_order ||--o{ trade_order_gift : "赠品明细"
    trade_order ||--o{ trade_order_status_log : "状态流转日志"
    trade_order ||--o{ trade_club_order_verification : "负责人短信验码"
    trade_order ||--o{ trade_delivery_acceptance : "客户签收批次"
    trade_delivery_acceptance ||--o{ trade_delivery_acceptance_item : "逐行实签明细"
    aftersale_request ||--o{ aftersale_request_item : "售后商品明细"
    aftersale_request ||--o{ aftersale_event : "审核/质检/处理事件"
    aftersale_event ||--o{ aftersale_event_item : "事件实收商品行"
    aftersale_request ||--o{ aftersale_evidence : "售后照片凭证"

    trade_cart_item {
        bigint id PK
        bigint user_id
        bigint club_id
        bigint listing_id
        bigint sku_id
        int quantity
        tinyint selected
    }

    trade_order {
        bigint id PK
        varchar order_no UK
        varchar order_type
        varchar pay_mode
        bigint user_id
        bigint club_id
        bigint sales_owner_id
        bigint current_price_version_id
        decimal goods_amount
        decimal discount_amount
        decimal payable_amount
        varchar status
        datetime pay_expire_at
        datetime paid_at
        datetime completed_at
        datetime last_reminded_at
        bigint version
    }

    trade_order_item {
        bigint id PK
        bigint order_id FK
        bigint listing_id
        bigint spu_id
        bigint sku_id
        varchar spu_name_snapshot
        varchar sku_spec_snapshot
        int pieces_per_box
        int ordered_qty
        int shipped_qty
        int accepted_qty
        decimal unit_price
        decimal line_payable_amount
    }

    trade_order_address_snapshot {
        bigint id PK
        bigint order_id UK
        bigint source_address_id
        varchar receiver_name
        varchar receiver_phone
        varchar province_code
        varchar city_code
        varchar district_code
        varchar detail_address
    }

    trade_order_price_version {
        bigint id PK
        bigint order_id FK
        int version_no
        varchar source_type
        decimal original_amount
        decimal discount_rate
        decimal adjusted_amount
        varchar reason
        bigint operator_id
        tinyint is_active
        datetime created_at
    }

    trade_order_gift {
        bigint id PK
        bigint order_id FK
        bigint promo_rule_id
        bigint gift_sku_id
        varchar gift_name_snapshot
        int planned_qty
        int delivered_qty
    }

    trade_order_status_log {
        bigint id PK
        bigint order_id FK
        varchar from_status
        varchar to_status
        varchar operator_type
        bigint operator_id
        varchar remark
        datetime occurred_at
    }

    trade_club_order_verification {
        bigint id PK
        bigint order_id FK
        bigint club_id
        varchar target_phone
        varchar challenge_no UK
        varchar status
        datetime verified_at
        datetime expires_at
    }

    trade_delivery_acceptance {
        bigint id PK
        bigint order_id FK
        bigint shipment_id
        varchar accept_mode
        bigint confirmer_id
        varchar proof_keys_json
        datetime accepted_at
    }

    trade_delivery_acceptance_item {
        bigint id PK
        bigint acceptance_id FK
        bigint order_item_id FK
        int accepted_qty
        int rejected_qty
    }

    aftersale_request {
        bigint id PK
        varchar aftersale_no UK
        bigint order_id
        bigint user_id
        bigint club_id
        varchar aftersale_type
        varchar source_channel
        varchar status
        varchar reason_code
        varchar reason_detail
        decimal refund_amount
        varchar return_tracking_no
        bigint version
    }

    aftersale_request_item {
        bigint id PK
        bigint aftersale_id FK
        bigint order_item_id
        bigint shipment_id
        bigint sku_id
        int applied_qty
        int approved_qty
        int warehouse_received_qty
    }

    aftersale_event {
        bigint id PK
        bigint aftersale_id FK
        varchar event_type
        bigint operator_id
        varchar remark
        datetime occurred_at
    }

    aftersale_event_item {
        bigint id PK
        bigint event_id FK
        bigint request_item_id FK
        int processed_qty
        varchar quality_result
    }

    aftersale_evidence {
        bigint id PK
        bigint aftersale_id FK
        varchar stage
        varchar file_key
        datetime created_at
    }
```

## 3. 关键索引与删除策略

- `trade_cart_item`（策略 C）：`uk_cart_user_club_sku (user_id, club_id, sku_id)`，可物理删除。
- `trade_order`（策略 A）：`uk_trade_order_no (order_no)`、`idx_order_user (user_id, status, id)`、`idx_order_club (club_id, status, id)`、`idx_order_expire (status, pay_expire_at)`（支撑待付超时关单扫描）。
- `aftersale_request`（策略 A）：`uk_aftersale_no (aftersale_no)`、`idx_aftersale_order (order_id, status, id)`、`idx_aftersale_user (user_id, status, id)`。
