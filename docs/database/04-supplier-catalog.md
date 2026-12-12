# 04 · 供应商档案与品类商品主档域（`mall-supply` · `supply_supplier*` + `mall-catalog` · `catalog_*`）

覆盖管理后台 1207 原型「供应商管理」下全部三个菜单：04 供应商列表、05 品类管理、06 商品列表。

## 1. 模块边界与分工切分

- **`mall-supply`（供应商档案组 · 5 张表）**：`supply_supplier`、`supply_supplier_contact`、`supply_supplier_bank_account`、`supply_supplier_certificate`、`supply_supplier_offer`。
  - 与供应链同事负责的仓库/备货/库存/发货（19 张表）互不干扰，通过 `mall-supply` 内部清晰分包隔离。
- **`mall-catalog`（品类与商品主档组 · 4 张表）**：`catalog_category`、`catalog_spu`、`catalog_product_attribute`、`catalog_sku`。
  - 与在售运营同事负责的 `catalog_listing`、`catalog_listing_image`、`catalog_cash_discount_rule`、`catalog_promo_gift_rule` 清晰解耦。
- **跨模块无物理 FK**：`catalog_spu.supplier_id -> supply_supplier.id` 以及 `supply_supplier_offer.spu_id -> catalog_spu.id` 均为逻辑引用，通过 `mall-application` 编排双方 `api` 校验有效性。

## 2. 分域 ER 图（9 张表）

```mermaid
erDiagram
    supply_supplier ||--o{ supply_supplier_contact : "联系人"
    supply_supplier ||--o{ supply_supplier_bank_account : "收款银行账户"
    supply_supplier ||--o{ supply_supplier_certificate : "资质证照"
    supply_supplier ||--o{ supply_supplier_offer : "可供商品报价"
    catalog_category ||--o{ catalog_category : "上下级分类"
    catalog_category ||--o{ catalog_spu : "归属品类"
    catalog_spu ||--o{ catalog_product_attribute : "商品属性参数"
    catalog_spu ||--o{ catalog_sku : "销售规格SKU"
    supply_supplier ||--o{ catalog_spu : "默认供应商(跨模块逻辑)"
    catalog_spu ||--o{ supply_supplier_offer : "被报价商品(跨模块逻辑)"

    supply_supplier {
        bigint id PK
        varchar supplier_code UK
        varchar name
        varchar cooperation_status
        tinyint enabled
        varchar credit_code
        varchar province_code
        varchar city_code
        varchar detail_address
        tinyint deleted
        bigint version
    }

    supply_supplier_contact {
        bigint id PK
        bigint supplier_id FK
        varchar contact_name
        varchar phone
        varchar email
        varchar position
        tinyint is_default
        tinyint deleted
    }

    supply_supplier_bank_account {
        bigint id PK
        bigint supplier_id FK
        varchar account_name
        varchar bank_name
        varchar account_no
        varchar branch_name
        tinyint is_default
        tinyint deleted
    }

    supply_supplier_certificate {
        bigint id PK
        bigint supplier_id FK
        varchar cert_type
        varchar cert_no
        varchar file_key
        date expires_on
        tinyint deleted
    }

    supply_supplier_offer {
        bigint id PK
        bigint supplier_id FK
        bigint spu_id
        bigint sku_id
        decimal supply_price
        varchar quote_unit
        int min_order_qty
        date valid_from
        date valid_to
        tinyint enabled
        tinyint deleted
        bigint version
    }

    catalog_category {
        bigint id PK
        varchar code UK
        varchar name
        bigint parent_id FK
        int level
        int sort_order
        varchar default_credit_term_code
        tinyint enabled
        tinyint deleted
        bigint version
    }

    catalog_spu {
        bigint id PK
        varchar code UK
        varchar name
        bigint category_id FK
        bigint supplier_id
        varchar brand_name
        varchar unit_name
        varchar master_status
        tinyint enabled
        tinyint deleted
        bigint version
    }

    catalog_product_attribute {
        bigint id PK
        bigint spu_id FK
        varchar attr_name
        varchar attr_value
        int sort_order
    }

    catalog_sku {
        bigint id PK
        bigint spu_id FK
        varchar sku_code UK
        varchar spec_summary
        json spec_json
        decimal base_price
        int pieces_per_box
        varchar barcode
        varchar status
        bigint version
    }
```

## 3. 核心表设计字典

### 3.1 `supply_supplier`（供应商主档 · 策略 B：无业务引用可逻辑删）

| 字段 | 类型 | 必填 | 约束 / 说明 |
|---|---|---|---|
| `id` | `BIGINT UNSIGNED` | 是 | `PK` |
| `supplier_code` | `VARCHAR(64)` | 是 | `UK (supplier_code)`，供应商编号（逻辑删除后编码仍保留唯一性） |
| `name` | `VARCHAR(128)` | 是 | 供应商全称 |
| `cooperation_status` | `VARCHAR(32)` | 是 | `COOPERATING`（合作中）/ `PAUSED`（暂停）/ `TERMINATED`（终止合作） |
| `enabled` | `TINYINT(1)` | 是 | 独立启停标记；选品与采购须同时校验 `deleted = 0 AND enabled = 1 AND cooperation_status = 'COOPERATING'` |
| `credit_code` | `VARCHAR(64)` | 否 | 统一社会信用代码 |
| `province_code` / `city_code` / `detail_address` | `VARCHAR` | 否 | 地区与地址 |
| `remark` | `VARCHAR(500)` | 否 | 备注 |
| `deleted` | `TINYINT(1)` | 是 | 默认 `0`；存在采购/商品/应付引用时禁止删除 |
| 公共列 | — | 是 | `version`、`created_by`、`updated_by`、`created_at`、`updated_at` |

- **索引**：`uk_supplier_code (supplier_code)`、`idx_supplier_status (deleted, enabled, cooperation_status, id)`、`idx_supplier_name (name)`。
- **4 张明细子表**：`supply_supplier_contact`、`supply_supplier_bank_account`、`supply_supplier_certificate`、`supply_supplier_offer` 均建 `idx_*_supplier (supplier_id, deleted, id)`；`supply_supplier_offer` 另建 `idx_supplier_offer_spu (spu_id, deleted, enabled)` 支持按商品反查可选供应商。

### 3.2 `catalog_category`（商品品类 · 策略 B：无子品类及商品引用可逻辑删）

| 字段 | 类型 | 必填 | 约束 / 说明 |
|---|---|---|---|
| `id` | `BIGINT UNSIGNED` | 是 | `PK` |
| `code` | `VARCHAR(64)` | 是 | `UK (code)`，品类编码 |
| `name` | `VARCHAR(80)` | 是 | 品类名称 |
| `parent_id` | `BIGINT UNSIGNED` | 否 | 上级品类 ID（顶级为 `NULL`） |
| `level` | `TINYINT` | 是 | 层级（`1`/`2`/`3`） |
| `sort_order` | `INT` | 是 | 默认 `0` |
| `default_credit_term_code` | `VARCHAR(32)` | 否 | 账期默认档位引用（支持按品类决定账期，混单取最短） |
| `enabled` | `TINYINT(1)` | 是 | 默认 `1`；停用后控制前端目录可见性 |
| `deleted` | `TINYINT(1)` | 是 | 默认 `0` |
| 公共列 | — | 是 | `version`、`created_by`、`updated_by`、`created_at`、`updated_at` |

- **索引**：`uk_category_code (code)`、`idx_category_parent (deleted, parent_id, sort_order, id)`。

### 3.3 `catalog_spu` & `catalog_product_attribute` & `catalog_sku`

- **`catalog_spu`**（策略 B，草稿无引用可删，发布/成交后禁删仅停用）：
  - `id` (`PK`)、`code` (`UK`)、`name`、`category_id`、`supplier_id`（草稿可空，正式发布前校验）、`brand_name`、`unit_name`（基本计量单位如“件”）、`master_status`（`DRAFT` / `ACTIVE` / `DISCONTINUED`）、`enabled`、`deleted` + 公共列。
  - 索引：`uk_spu_code (code)`、`idx_spu_category (deleted, category_id, id)`、`idx_spu_supplier (deleted, supplier_id, id)`、`idx_spu_status (deleted, master_status, enabled, id)`。
- **`catalog_product_attribute`**（策略 C，随 SPU 编辑覆盖保存）：`id`、`spu_id`、`attr_name`、`attr_value`、`sort_order`。
- **`catalog_sku`**（策略 A，一经生成发布或交易引用严禁删除）：
  - `id` (`PK`)、`spu_id`、`sku_code` (`UK`)、`spec_summary`（如“红色 / 12件装”）、`spec_json`（结构化规格 KV）、`base_price`（`DECIMAL(18,2)` 基准售价）、`pieces_per_box`（箱规换算件数，默认 `1`）、`barcode`、`status`（`ENABLED` / `DISABLED`）+ 公共列。
  - 索引：`uk_sku_code (sku_code)`、`idx_sku_spu (spu_id, status, id)`。
