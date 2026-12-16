# 06 · 仓储、备货采购与仓配履约域（`mall-supply` · 仓储履约侧）

基于 1207 后台原型（`warehouse-detail.js`、`stock-procurement-model.js`、`bulk-transfer.js`、`inbound-checklist.js`、`hq-flow.js`）重构，**纠偏 12月11日旧 HTML 缺失通用库存流水账、缺失批量调拨转出单的问题**。

## 当前实现与基线的差异

履约任务、发货、配送异常和订单赠品流水采用 V202612152000 的业务编号。其余图表保留最初 122 表基线。[V202612141330](../../mall-application/src/main/resources/db/migration/V202612141330__supply_warehouse_and_procurement_refinements.sql) 追加仓库档案和覆盖范围、逐行收货仓址、审批修订与签收差异等数据，允许采购发货的供应商和参考价为空。V202612151100 追加误建仓逻辑删除标记、来源批次、库存人工操作、受控凭证及单据快照。调拨收货地址、签收凭证和差异原因复用 receiver_address、proof_keys_json 和 exception_note。仅无业务引用的误建仓允许置 `deleted = 1`，仓库编号及授权单元唯一约束保留。库存更正新增流水，原单据保留。实际字段、索引、默认值和历史数据处理以[增量迁移](../../mall-application/src/main/resources/db/migration/V202612151100__supply_warehouse_and_planning.sql)及[仓库与备货说明](../architecture/仓库与备货.md)为准。订单预占、配送和售后延续原设计边界。

## 1. 核心纠偏与设计原则

1. **补齐通用库存流水账 `supply_inventory_ledger`**：所有采购验收、手工入库、调拨出入库、订单占用/实扣/释放、售后退货入库均同事务写入流水，支持按单据号防重与库存核对。
2. **补齐批量调拨转出主单 `supply_transfer_order` & 明细**：对齐 `bulk-transfer.js`（共用运单与转出凭证照片），与区域仓签收入库 `supply_transfer_receipt` 形成完整闭环。
3. **底层数量统一以“件”计量**：箱规换算在单据快照留痕，避免换算漂移。
4. 订单履约通过 `order_no` 关联销售订单，赠品流水还按 `sku_code` 关联规格，涉及售后时按 `aftersale_no` 关联售后单。仓库授权与库存仍按现有字段关联。

## 2. 分域 ER 图（19 张表）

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
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(32) task_no UK "履约任务单号"
        varchar(32) order_no "销售订单号，逻辑关联 trade_order.order_no"
        bigint warehouse_id "BIGINT UNSIGNED，发货仓库ID"
        varchar(32) status "状态(PENDING/PARTIAL_SHIPPED/SHIPPED/CANCELLED)"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        bigint updated_by "BIGINT UNSIGNED，最后修改人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        datetime(6) updated_at "更新时间(UTC)"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    supply_shipment {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(32) shipment_no UK "配送单号"
        bigint task_id "BIGINT UNSIGNED，履约任务ID"
        varchar(32) order_no "销售订单号，逻辑关联 trade_order.order_no"
        bigint warehouse_id "BIGINT UNSIGNED，发货仓库ID"
        varchar(24) delivery_mode "配送方式(EXPRESS物流/SELF_DELIVERY自送/INSTALL含安装)"
        bigint carrier_id "BIGINT UNSIGNED，承运商ID，可空"
        varchar(64) tracking_no "物流运单号，可空"
        json photo_keys_json "出库/配送照片Key列表，可空"
        varchar(32) status "状态(SHIPPED/DELIVERED/ACCEPTED/EXCEPTION)"
        datetime(6) shipped_at "出库时间(UTC)"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        bigint updated_by "BIGINT UNSIGNED，最后修改人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        datetime(6) updated_at "更新时间(UTC)"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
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
        bigint id PK "BIGINT UNSIGNED，主键ID"
        bigint shipment_id "BIGINT UNSIGNED，配送单ID"
        varchar(32) order_no "销售订单号，逻辑关联 trade_order.order_no"
        bigint order_item_id "BIGINT UNSIGNED，逻辑引用trade_order_item.id"
        varchar(32) exception_type "异常类型(PARTIAL_REJECT/SHORT_DELIVERY/DAMAGED)"
        int affected_qty "异常影响件数"
        varchar(32) resolution "裁定方案(RESHIP补发/SHORT_CLOSE少交结单)，可空"
        json evidence_keys_json "客户同意/仓配核量凭据Key列表，可空"
        varchar(32) status "状态(OPEN/RESOLVED)"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        bigint updated_by "BIGINT UNSIGNED，最后修改人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        datetime(6) updated_at "更新时间(UTC)"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    supply_order_gift_movement {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(32) order_no "销售订单号，逻辑关联 trade_order.order_no"
        bigint shipment_id "BIGINT UNSIGNED，关联配送单ID，可空"
        varchar(32) aftersale_no "售后单号，逻辑关联 aftersale_request.aftersale_no，可空"
        varchar(64) sku_code "赠品规格编码，逻辑关联 catalog_sku.sku_code"
        varchar(16) direction "方向(OUT发放/RETURN回收)"
        int qty "变动件数"
        datetime(6) occurred_at "发生时间(UTC)"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint updated_by "BIGINT UNSIGNED，更新人员工ID，未知或无员工时为空，可空"
        datetime(6) updated_at "更新时间（UTC），未知历史值为空，可空"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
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
| `supply_fulfillment_task` | A | 按 `order_no` 和仓库拆分履约任务，任务编号为 `task_no` |
| `supply_shipment` / `_item` | A | 支持分批出库与赠品随批记录（`is_gift`）；累计实发不得超订单行数量 |
| `supply_delivery_exception` | A | 客户拒收、少交裁定，留存客户同意与财务调额凭据 |
| `supply_order_gift_movement` | A | 用 `order_no` 定位原单，以 `sku_code` 标记赠品，保留发出或退回流水 |

## 业务编号与索引

以下表按 [V202612152000](../../mall-application/src/main/resources/db/migration/V202612152000__use_business_keys_only.sql) 的迁移结果列示。仅对下列各表，图中标注“可空”的字段允许 NULL，其余字段不允许 NULL。箭头表示逻辑关联，括号中的多个字段共同定位同一条记录。

| 表名 | 业务编号关联 | 主键以外的索引 |
|---|---|---|
| `supply_fulfillment_task` | `order_no` → `trade_order.order_no` | 唯一 `uk_supply_fulfillment_task_task_no (task_no)`<br>`idx_fulfill_wh_status (warehouse_id, status, id)`<br>`idx_supply_fulfillment_task_order_no (order_no)` |
| `supply_shipment` | `order_no` → `trade_order.order_no` | 唯一 `uk_supply_shipment_shipment_no (shipment_no)`<br>`idx_shipment_order (order_no, status)`<br>`idx_shipment_task (task_id)`<br>`idx_supply_shipment_order_no (order_no)` |
| `supply_delivery_exception` | `order_no` → `trade_order.order_no` | `idx_deliv_exc_order (order_no, status)`<br>`idx_supply_delivery_exception_order_no (order_no)` |
| `supply_order_gift_movement` | `order_no` → `trade_order.order_no`<br>`aftersale_no` → `aftersale_request.aftersale_no`<br>`sku_code` → `catalog_sku.sku_code` | `idx_gift_move_order (order_no, direction)`<br>`idx_supply_order_gift_movement_aftersale_no (aftersale_no)`<br>`idx_supply_order_gift_movement_order_no (order_no)`<br>`idx_supply_order_gift_movement_sku_code (sku_code)` |
