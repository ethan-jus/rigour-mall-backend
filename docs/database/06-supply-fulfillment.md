# 06 · 仓储、备货采购与仓配履约域（`mall-supply` · 仓储履约侧）

基于 1207 后台原型（`warehouse-detail.js`、`stock-procurement-model.js`、`bulk-transfer.js`、`inbound-checklist.js`、`hq-flow.js`）重构，**纠偏 12月11日旧 HTML 缺失通用库存流水账、缺失批量调拨转出单的问题**。

## 当前实现与基线的差异

以下图表描述最初 122 表基线。[V202612141330](../../mall-application/src/main/resources/db/migration/V202612141330__supply_warehouse_and_procurement_refinements.sql) 追加仓库档案和覆盖范围、逐行收货仓址、审批修订与签收差异等数据，允许采购发货的供应商和参考价为空。V202612151100 追加误建仓逻辑删除标记、来源批次、库存人工操作、受控凭证及单据快照。调拨收货地址、签收凭证和差异原因复用 receiver_address、proof_keys_json 和 exception_note。仅无业务引用的误建仓允许置 `deleted = 1`，仓库编号及授权单元唯一约束保留。库存更正新增流水，原单据保留。实际字段、索引、默认值和历史数据处理以[增量迁移](../../mall-application/src/main/resources/db/migration/V202612151100__supply_warehouse_and_planning.sql)及[仓库与备货说明](../architecture/仓库与备货.md)为准。订单预占、配送和售后延续原设计边界。

## 1. 核心纠偏与设计原则

1. **补齐通用库存流水账 `supply_inventory_ledger`**：所有采购验收、手工入库、调拨出入库、订单占用/实扣/释放、售后退货入库均同事务写入流水，支持按单据号防重与库存核对。
2. **补齐批量调拨转出主单 `supply_transfer_order` & 明细**：对齐 `bulk-transfer.js`（共用运单与转出凭证照片），与区域仓签收入库 `supply_transfer_receipt` 形成完整闭环。
3. **底层数量统一以“件”计量**：箱规换算在单据快照留痕，避免换算漂移。
4. **无跨模块物理 FK**：`supply_warehouse.iam_unit_id`、`sku_id`、`order_id` 均为 `BIGINT UNSIGNED` 逻辑引用。

## 2. 分域 ER 图（18 张表）

```mermaid
erDiagram
    supply_warehouse ||--o{ supply_warehouse_inventory : "库存余额"
    supply_warehouse ||--o{ supply_inventory_ledger : "库存流水"
    supply_stock_plan ||--o{ supply_stock_plan_item : "备货明细"
    supply_stock_plan ||--o{ supply_stock_plan_review : "审批记录"
    supply_stock_plan ||--o{ supply_purchase_delivery : "供应商发货批次"
    supply_purchase_delivery ||--o{ supply_purchase_delivery_item : "发货明细"
    supply_purchase_delivery ||--o{ supply_purchase_receipt : "到货验收单"
    supply_purchase_receipt ||--o{ supply_purchase_receipt_item : "逐行合格/拒收实收"
    supply_transfer_order ||--o{ supply_transfer_order_item : "批量调拨转出明细"
    supply_transfer_order ||--o{ supply_transfer_receipt : "目标仓签收入库"
    supply_transfer_receipt ||--o{ supply_transfer_receipt_item : "调拨实收明细"
    supply_fulfillment_task ||--o{ supply_shipment : "分批出库配送"
    supply_shipment ||--o{ supply_shipment_item : "出库商品明细"
    supply_shipment ||--o{ supply_delivery_exception : "拒收/少交异常"

    supply_warehouse {
        bigint id PK
        varchar warehouse_code UK
        varchar name
        varchar warehouse_type
        bigint iam_unit_id UK
        varchar province_code
        varchar city_code
        varchar status
        bigint version
    }

    supply_warehouse_inventory {
        bigint id PK
        bigint warehouse_id FK
        bigint sku_id
        int available_qty
        int reserved_qty
        int in_transit_qty
        int safety_stock_qty
        bigint version
    }

    supply_inventory_ledger {
        bigint id PK
        bigint warehouse_id FK
        bigint sku_id
        varchar biz_type
        varchar biz_no
        bigint biz_item_id
        int delta_available
        int delta_reserved
        int after_available
        datetime occurred_at
    }

    supply_stock_plan {
        bigint id PK
        varchar plan_no UK
        bigint warehouse_id FK
        varchar plan_month
        varchar status
        bigint applicant_id
        bigint version
    }

    supply_stock_plan_item {
        bigint id PK
        bigint plan_id FK
        bigint sku_id
        bigint supplier_id
        int requested_qty
        int approved_qty
        int received_qty
    }

    supply_stock_plan_review {
        bigint id PK
        bigint plan_id FK
        bigint reviewer_id
        varchar decision
        varchar comment
        datetime reviewed_at
    }

    supply_purchase_delivery {
        bigint id PK
        varchar delivery_no UK
        bigint plan_id FK
        bigint supplier_id
        varchar carrier_name
        varchar tracking_no
        varchar purchase_file_key
        varchar status
        bigint version
    }

    supply_purchase_delivery_item {
        bigint id PK
        bigint delivery_id FK
        bigint plan_item_id FK
        bigint sku_id
        int shipped_qty
        decimal unit_cost
    }

    supply_purchase_receipt {
        bigint id PK
        varchar receipt_no UK
        bigint delivery_id FK
        bigint warehouse_id FK
        bigint inspector_id
        varchar status
        datetime inspected_at
    }

    supply_purchase_receipt_item {
        bigint id PK
        bigint receipt_id FK
        bigint delivery_item_id FK
        bigint sku_id
        int qualified_qty
        int rejected_qty
        varchar diff_reason
    }

    supply_transfer_order {
        bigint id PK
        varchar transfer_no UK
        bigint from_warehouse_id FK
        bigint to_warehouse_id FK
        varchar carrier_name
        varchar tracking_no
        varchar photo_keys_json
        varchar status
        bigint version
    }

    supply_transfer_order_item {
        bigint id PK
        bigint transfer_order_id FK
        bigint sku_id
        int shipped_qty
    }

    supply_transfer_receipt {
        bigint id PK
        varchar receipt_no UK
        bigint transfer_order_id FK
        bigint to_warehouse_id FK
        bigint receiver_id
        varchar status
        datetime received_at
    }

    supply_transfer_receipt_item {
        bigint id PK
        bigint transfer_receipt_id FK
        bigint transfer_item_id FK
        bigint sku_id
        int received_qty
        int damaged_qty
    }

    supply_fulfillment_task {
        bigint id PK
        varchar task_no UK
        bigint order_id
        bigint warehouse_id FK
        varchar status
        bigint version
    }

    supply_shipment {
        bigint id PK
        varchar shipment_no UK
        bigint task_id FK
        bigint order_id
        bigint warehouse_id FK
        varchar delivery_mode
        varchar carrier_name
        varchar tracking_no
        varchar photo_keys_json
        varchar status
        datetime shipped_at
        bigint version
    }

    supply_shipment_item {
        bigint id PK
        bigint shipment_id FK
        bigint order_item_id
        bigint sku_id
        tinyint is_gift
        int shipped_qty
    }

    supply_delivery_exception {
        bigint id PK
        bigint shipment_id FK
        bigint order_id
        bigint order_item_id
        varchar exception_type
        int affected_qty
        varchar resolution
        varchar evidence_keys_json
        varchar status
        bigint version
    }
```

## 3. 表清单与关键约束说明

| 表名 | 策略 | 核心索引与业务约束 |
|---|---|---|
| `supply_warehouse` | A | `uk_warehouse_code (warehouse_code)`、`uk_warehouse_iam_unit (iam_unit_id)`；`warehouse_type`: `HQ`(总部仓) / `REGIONAL`(区域仓) |
| `supply_warehouse_inventory` | A | `uk_inv_wh_sku (warehouse_id, sku_id)`；乐观锁 `version` 防止并发超卖 |
| `supply_inventory_ledger` | A | 只追加，`uk_inv_ledger_idem (biz_type, biz_no, biz_item_id)` 防止重复过账 |
| `supply_stock_plan` / `_item` / `_review` | B/A | 备货草稿可删，提交审批后禁删；审批记录只追加 |
| `supply_purchase_delivery` / `_item` | A | 记录采购发货单与原件 Key（`purchase_file_key`） |
| `supply_purchase_receipt` / `_item` | A | 仅合格件 `qualified_qty` 过账入库，拒收与短缺留痕 |
| `supply_transfer_order` / `_item` | A | 批量调拨转出，共用运单号与转出照片 |
| `supply_transfer_receipt` / `_item` | A | 区域仓实收过账，查看核对清单不触发过账 |
| `supply_fulfillment_task` | A | 订单按仓拆分履约任务，`idx_fulfill_wh_status (warehouse_id, status, id)` |
| `supply_shipment` / `_item` | A | 支持分批出库与赠品随批记录（`is_gift`）；累计实发不得超订单行数量 |
| `supply_delivery_exception` | A | 客户拒收、少交裁定，留存客户同意与财务调额凭据 |
