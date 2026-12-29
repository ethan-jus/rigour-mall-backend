# 06 · 仓储、备货采购与仓配履约域（`mall-supply` · 仓储履约侧）

基于 1207 后台原型（`warehouse-detail.js`、`stock-procurement-model.js`、`bulk-transfer.js`、`inbound-checklist.js`、`hq-flow.js`）重构，**纠偏 12月11日旧 HTML 缺失通用库存流水账、缺失批量调拨转出单的问题**。

## 当前实现与基线的差异

履约任务、发货、配送异常和订单赠品流水采用 V202612152000 的业务编号。其余图表保留最初 122 表基线。[V202612141330](../../mall-application/src/main/resources/db/migration/V202612141330__supply_warehouse_and_procurement_refinements.sql) 追加仓库档案和覆盖范围、逐行收货仓址、审批修订与签收差异等数据，允许采购发货的供应商和参考价为空。V202612151100 追加误建仓逻辑删除标记、来源批次、库存人工操作、受控凭证及单据快照。调拨收货地址、签收凭证和差异原因复用 receiver_address、proof_keys_json 和 exception_note。仅无业务引用的误建仓允许置 `deleted = 1`，仓库编号及授权单元唯一约束保留。库存更正新增流水，原单据保留。实际字段、索引、默认值和历史数据处理以[增量迁移](../../mall-application/src/main/resources/db/migration/V202612151100__supply_warehouse_and_planning.sql)及[仓库与备货说明](../architecture/仓库与备货.md)为准。订单预占、配送和售后延续原设计边界。

[V202612161707](../../mall-application/src/main/resources/db/migration/V202612161707__supply_order_fulfillment.sql) 新增订单履约请求和来源行，登记客户出库按钮 `warehouseDetail.ship`（`2117`，`ASSIGNED`），不自动授权角色。系统提报加急备货时 `supply_stock_plan.applicant_id` 为空。预占、实扣和释放流水通过 `supply_inventory_ledger.fulfillment_line_id` 关联同一履约行。出库时 `supply_shipment.carrier_name` 保存承运商名称快照。历史任务和配送不补造来源行。下方基线图不含本次增量。

[V202612161708](../../mall-application/src/main/resources/db/migration/V202612161708__supply_customer_acceptance_permission.sql) 仅在仓库明细页面（`1010`）下登记客户签收按钮 `warehouseDetail.accept`（`2118`，`ASSIGNED`），不自动授权角色。办理时取页面与按钮的仓库范围交集。出库和调拨签收权限不能代替客户签收权限。若父页面不符、权限编号或编码已占用，或有角色已引用 `2118`，迁移会在写入前停止。应先核对权限目录和已有授权。

[V202612291400](../../mall-application/src/main/resources/db/migration/V202612291400__supply_urgent_plan_auto_approval.sql) 将有有效履约行、任务未撤销且申请人 ID 为空的待审加急计划转为 `APPROVED`。计划版本加一，明细 `approved_qty` 取 `requested_qty`。新自动计划在接单事务中直接写入相同状态和数量，均不产生员工审批记录。

仅在所有仓都未实发时允许整单撤销。各仓任务转为 `CANCELLED`，库存按原预占流水退回原批次，追加 `ORDER_RELEASE` 流水，再优先补占同仓同规格的其他缺货订单。历史待审加急计划转为 `CLOSED`。已批准计划（含系统免审）保留登记发货和验收能力，到货后不再补占已撤销的任务。

客户签收按配送批次登记。仓储侧用 `supply_fulfillment_request` 的 `ACCEPT` 动作和 `shipment_no` 唯一定位一次员工登记，`result_json` 保存签收登记号、配送批次、签收时间、凭证键和逐行实签、拒收数量快照。交易侧按 [V202612161641](../../mall-application/src/main/resources/db/migration/V202612161641__trade_acceptance_source.sql) 用 `item_kind` 和 `order_item_id` 区分实购和赠品，`short_qty` 记录短收件数。仓储配送明细的赠品行号另存于 `order_gift_id`。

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
| `supply_fulfillment_request` | A | 同一 `action_code` 内，`request_key` 和 `business_no` 分别唯一。接单 `CREATE`、撤销 `CANCEL` 使用 `order_no`，出库 `SHIP` 使用 `task_no`，签收 `ACCEPT` 使用 `shipment_no`。`result_json` 保存首次成功结果 |
| `supply_fulfillment_line` | A | `(task_id, item_kind, source_line_id)` 唯一。接单时仅缺货行关联加急计划，非空 `urgent_plan_id` 唯一。应发、预占和实发均以基础件计，预占与实发之和不得超过应发量 |
| `supply_evidence` | C/A | 未绑定的临时凭证过期可清理，绑定后保留。客户签收凭证使用 `CUSTOMER_ACCEPTANCE`。按 `file_key` 唯一定位，按 `idx_evidence_biz (biz_type, biz_id)` 回查单据凭证，读取时校验所属仓库权限 |
| `supply_shipment` / `_item` | A | 按配送批次记录实发。新配送明细的实购行只写 `order_item_id`，赠品行只写 `order_gift_id` 并标记 `is_gift = 1`。累计实发不得超过订单行数量 |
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
