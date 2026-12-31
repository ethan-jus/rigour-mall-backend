# 04 · 供应商档案与品类商品主档域（`mall-supply` · `supply_supplier*` + `mall-catalog` · `catalog_*`）

覆盖管理后台 1207 原型「供应商管理」下全部三个菜单：04 供应商列表、05 品类管理、06 商品列表。

## 1. 模块边界与分工切分

- **`mall-supply`（供应商档案组 · 5 张表）**：`supply_supplier`、`supply_supplier_contact`、`supply_supplier_bank_account`、`supply_supplier_certificate`、`supply_supplier_offer`。
  - 与供应链同事负责的仓库/备货/库存/发货（19 张表）互不干扰，通过 `mall-supply` 内部清晰分包隔离。
- **`mall-catalog`（品类与商品主档组 · 4 张表）**：`catalog_category`、`catalog_spu`、`catalog_product_attribute`、`catalog_sku`。
  - 与在售运营同事负责的 `catalog_listing`、`catalog_listing_image`、`catalog_cash_discount_rule`、`catalog_promo_gift_rule` 清晰解耦。
- **跨模块无物理 FK**：`catalog_spu.supplier_code -> supply_supplier.supplier_code` 以及 `supply_supplier_offer.spu_id -> catalog_spu.id` 均为逻辑引用，通过 `mall-application` 编排双方 `api` 校验有效性。

## 2. 分域 ER 图（9 张表）

```mermaid
erDiagram
    supply_supplier ||--o{ supply_supplier_contact : "联系人"
    supply_supplier ||--o{ supply_supplier_bank_account : "收款银行账户"
    supply_supplier ||--o{ supply_supplier_certificate : "资质证照"
    supply_supplier ||--o{ supply_supplier_offer : "可供商品报价"
    catalog_category |o--o{ catalog_category : "parent_code 上下级分类"
    catalog_category ||--o{ catalog_spu : "category_code 归属品类"
    catalog_spu ||--o{ catalog_product_attribute : "product_code 商品属性参数"
    catalog_spu ||--o{ catalog_sku : "product_code 销售规格SKU"
    supply_supplier |o--o{ catalog_spu : "supplier_code 默认供应商(跨模块逻辑)"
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
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(64) code UK "品类编码(永久唯一)"
        varchar(80) name "品类名称"
        varchar(64) parent_code "上级品类编码，逻辑关联 catalog_category.code，可空"
        tinyint level "层级(1/2/3)"
        int sort_order "排序值"
        varchar(32) default_credit_term_code "默认账期档位编码，可空"
        tinyint(1) enabled "启用标记"
        tinyint(1) deleted "逻辑删除标记(1已删/0未删)"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        bigint updated_by "BIGINT UNSIGNED，最后修改人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        datetime(6) updated_at "更新时间(UTC)"
    }

    catalog_spu {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(64) code UK "商品主档编码(永久唯一)"
        varchar(160) name "商品名称"
        varchar(64) category_code "品类编码，逻辑关联 catalog_category.code"
        varchar(64) supplier_code "供应商编码，逻辑关联 supply_supplier.supplier_code，可空"
        varchar(80) brand_name "品牌名称，可空"
        varchar(32) unit_name "基本计量单位"
        varchar(32) master_status "主档状态(DRAFT/ACTIVE/DISCONTINUED)"
        tinyint(1) enabled "启用标记"
        tinyint(1) deleted "逻辑删除标记(1已删/0未删)"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        bigint updated_by "BIGINT UNSIGNED，最后修改人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        datetime(6) updated_at "更新时间(UTC)"
    }

    catalog_product_attribute {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(64) product_code "商品编码，逻辑关联 catalog_spu.code"
        varchar(64) attr_name "属性名"
        varchar(255) attr_value "属性值"
        int sort_order "排序值"
        datetime(6) created_at "创建时间(UTC)"
        datetime(6) updated_at "更新时间(UTC)"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，未知或无员工时为空，可空"
        bigint updated_by "BIGINT UNSIGNED，更新人员工ID，未知或无员工时为空，可空"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    catalog_sku {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(64) product_code "商品编码，逻辑关联 catalog_spu.code"
        varchar(64) sku_code UK "SKU唯一编码"
        varchar(255) spec_summary "规格摘要展示"
        json spec_json "结构化规格KV，可空"
        decimal base_price "DECIMAL(18,2)，基准售价"
        int pieces_per_box "箱规换算件数"
        varchar(16) sale_uom "销售单位(PIECE件/BOX箱)"
        int min_sale_qty "最小起订数量"
        varchar(64) barcode "商品条形码，可空"
        varchar(32) status "状态(ENABLED/DISABLED)"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        bigint updated_by "BIGINT UNSIGNED，最后修改人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        datetime(6) updated_at "更新时间(UTC)"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }
```

## 3. 核心表设计字典

### 3.1 `supply_supplier`（供应商主档 · 策略 B：无业务引用可逻辑删）

| 字段 | 类型 | 必填 | 约束 / 说明 |
|---|---|---|---|
| `id` | `BIGINT UNSIGNED` | 是 | `PK` |
| `supplier_code` | `VARCHAR(64)` | 是 | `UK (supplier_code)`，供应商编号（逻辑删除后编码仍保留唯一性） |
| `name` | `VARCHAR(128)` | 是 | 供应商全称 |
| `cooperation_status` | `VARCHAR(32)` | 是 | `COOPERATING`（合作中）/ `PAUSED`（停止合作）/ `TERMINATED`（历史终止，归入停止合作） |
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
| `parent_code` | `VARCHAR(64)` | 否 | 上级品类编码，逻辑引用 `catalog_category.code`。顶级品类留空 |
| `level` | `TINYINT` | 是 | 层级（`1`/`2`/`3`） |
| `sort_order` | `INT` | 是 | 默认 `0` |
| `default_credit_term_code` | `VARCHAR(32)` | 否 | 账期默认档位引用（支持按品类决定账期，混单取最短） |
| `enabled` | `TINYINT(1)` | 是 | 默认 `1`；停用后控制前端目录可见性 |
| `deleted` | `TINYINT(1)` | 是 | 默认 `0` |
| `version` | `BIGINT UNSIGNED` | 是 | 乐观锁版本号 |
| `created_by` | `BIGINT UNSIGNED` | 否 | 创建人员工ID |
| `updated_by` | `BIGINT UNSIGNED` | 否 | 最后修改人员工ID |
| `created_at` | `DATETIME(6)` | 是 | 创建时间(UTC) |
| `updated_at` | `DATETIME(6)` | 是 | 更新时间(UTC) |

- 顶级品类区分空值与有效编码。查询下级按 `parent_code` 和排序字段定位。

### 3.3 `catalog_spu` & `catalog_product_attribute` & `catalog_sku`

- **`catalog_spu`**（策略 B，草稿无引用可删，发布/成交后禁删仅停用）：
  - `id` (`PK`)、`code` (`UK`)、`name`、`category_code`、`supplier_code`（草稿可空，正式发布前校验）、`brand_name`、`unit_name`（基本计量单位如“件”）、`master_status`（`DRAFT` / `ACTIVE` / `DISCONTINUED`）、`enabled`、`deleted` + 公共列。
  - 通过 `category_code` 关联品类，通过 `supplier_code` 关联默认供应商。
- **`catalog_product_attribute`**（策略 C，随 SPU 编辑覆盖保存）：`id`、`product_code`、`attr_name`、`attr_value`、`sort_order`。
- **`catalog_sku`**（策略 A，一经生成发布或交易引用严禁删除）：
  - `id` (`PK`)、`product_code`、`sku_code` (`UK`)、`spec_summary`（如“红色 / 12件装”）、`spec_json`（结构化规格 KV）、`base_price`（`DECIMAL(18,2)` 基准售价）、`pieces_per_box`（箱规换算件数，默认 `1`）、`sale_uom`、`min_sale_qty`、`barcode`、`status`（`ENABLED` / `DISABLED`）+ 公共列。
  - 通过 `product_code` 关联商品，同一商品下按 `sku_code` 区分规格。

## 业务编号与索引

以下表按 [V202612152000](../../mall-application/src/main/resources/db/migration/V202612152000__use_business_keys_only.sql) 的迁移结果列示。仅对下列各表，图中标注“可空”的字段允许 NULL，其余字段不允许 NULL。箭头表示逻辑关联，括号中的多个字段共同定位同一条记录。

| 表名 | 业务编号关联 | 主键以外的索引 |
|---|---|---|
| `catalog_category` | `parent_code` → `catalog_category.code` | 唯一 `uk_catalog_category_code (code)`<br>`idx_catalog_category_parent_code (parent_code)`<br>`idx_category_parent (deleted, parent_code, sort_order, id)` |
| `catalog_spu` | `category_code` → `catalog_category.code`<br>`supplier_code` → `supply_supplier.supplier_code` | 唯一 `uk_catalog_spu_code (code)`<br>`idx_catalog_spu_category_code (category_code)`<br>`idx_catalog_spu_supplier_code (supplier_code)`<br>`idx_spu_category (deleted, category_code, id)`<br>`idx_spu_status (deleted, master_status, enabled, id)`<br>`idx_spu_supplier (deleted, supplier_code, id)` |
| `catalog_product_attribute` | `product_code` → `catalog_spu.code` | `idx_catalog_product_attribute_product_code (product_code)`<br>`idx_prod_attr_spu (product_code, sort_order)` |
| `catalog_sku` | `product_code` → `catalog_spu.code` | 唯一 `uk_catalog_sku_sku_code (sku_code)`<br>`idx_catalog_sku_product_code (product_code)`<br>`idx_sku_spu (product_code, status, id)` |

### 在售清单排序索引

V202612310951 新增 `idx_listing_channel_created (channel_code, deleted, created_at, id)`，供后台按在售记录创建时间和主键倒序分页及导出。保留原更新时间索引。
