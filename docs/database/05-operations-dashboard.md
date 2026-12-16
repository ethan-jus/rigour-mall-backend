# 05 · 运营看板与实时数据中心读模型（`mall-operations` · `operations_*`）

覆盖管理后台 1207 原型「01 综合看板」「01B 商城实时数据中心」以及「02 用户列表 → 用户浏览记录」。

## 1. 架构与性能原则（对抗旧稿隐患）

- **读写分离与防拖库**：旧评审稿未建统计读模型，仅写“按查询口径计算”。若 01 综合看板与 01B 实时数据中心每次打开都对 `trade_order` / `trade_order_item` / `finance_receipt` 做全表 `GROUP BY`，会直接拉高交易主库 CPU 与锁争用。
- **双轨方案**：
  1. **高频宏观指标与地区地图/排行**（GMV、实收、订单量、品类占比、省市分布、俱乐部排行）：统一查本域预聚合读模型表（由事件监听或分钟级/小时级调度任务幂等刷新）；
  2. **强实时待办与低基数提醒**（待审核备货、待出库任务、待受理客服工单）：走各业务模块 `api` 的覆盖索引 `COUNT` 查询，并配合短时 Redis 缓存（如 30s~60s）。
- **只读原则**：任何看板查询接口**绝对不触发交易、财务或库存写入**。

## 2. 分域 ER 图（3 张核心表）

```mermaid
erDiagram
    operations_user_browse_event {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        bigint user_id "BIGINT UNSIGNED，商城用户ID"
        bigint club_id "BIGINT UNSIGNED，当时所选俱乐部ID，可空"
        varchar(40) sale_product_no "在售商品编号，逻辑关联 catalog_listing.sale_product_no，可空"
        bigint spu_id "BIGINT UNSIGNED，商品主档ID"
        varchar(32) source_page "来源页面(HOME/CATEGORY/SEARCH/BANNER)，可空"
        datetime(6) browsed_at "浏览时间(UTC)"
        mediumint duration_seconds "本次前台停留秒数，未采集为空"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，未知或无员工时为空，可空"
        datetime(6) created_at "创建时间（UTC），未知历史值为空，可空"
        bigint updated_by "BIGINT UNSIGNED，更新人员工ID，未知或无员工时为空，可空"
        datetime(6) updated_at "更新时间（UTC），未知历史值为空，可空"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    operations_daily_sales_summary {
        bigint id PK
        date stat_date
        bigint category_id
        int order_count
        int paid_order_count
        decimal order_amount
        decimal paid_amount
        decimal refund_amount
        int active_club_count
        datetime refreshed_at
    }

    operations_region_sales_summary {
        bigint id PK
        date stat_date
        varchar province_code
        varchar city_code
        bigint warehouse_id
        bigint club_id
        int order_count
        decimal net_sales_amount
        decimal receivable_amount
        decimal received_amount
        datetime refreshed_at
    }
```

## 3. 核心表设计字典

### 3.1 `operations_user_browse_event`（用户浏览记录 · 策略 A，只追加）

| 字段 | 类型 | 必填 | 约束 / 说明 |
|---|---|---|---|
| `id` | `BIGINT UNSIGNED` | 是 | `PK` |
| `user_id` | `BIGINT UNSIGNED` | 是 | 逻辑引用 `identity_user.id` |
| `club_id` | `BIGINT UNSIGNED` | 否 | 浏览时所选俱乐部 ID（逻辑引用 `customer_club.id`） |
| `sale_product_no` | `VARCHAR(40)` | 否 | 在售商品编号，逻辑引用 `catalog_listing.sale_product_no` |
| `spu_id` | `BIGINT UNSIGNED` | 是 | 商品主档 ID（逻辑引用 `catalog_spu.id`） |
| `source_page` | `VARCHAR(32)` | 否 | 来源入口（`HOME` / `CATEGORY` / `SEARCH` / `BANNER`） |
| `browsed_at` | `DATETIME(6)` | 是 | 浏览时间（UTC） |
| `duration_seconds` | `MEDIUMINT UNSIGNED` | 否 | 本次前台停留秒数，未采集为空 |
| `version` | `BIGINT UNSIGNED` | 是 | 乐观锁版本号 |
| `created_by` | `BIGINT UNSIGNED` | 否 | 创建人员工ID，未知或无员工时为空 |
| `created_at` | `DATETIME(6)` | 否 | 创建时间（UTC），未知历史值为空 |
| `updated_by` | `BIGINT UNSIGNED` | 否 | 更新人员工ID，未知或无员工时为空 |
| `updated_at` | `DATETIME(6)` | 否 | 更新时间（UTC），未知历史值为空 |
| `deleted` | `TINYINT(1)` | 是 | 逻辑删除标志，0有效、1已删除 |

- 用户浏览记录按用户与时间分页，商品维度可通过 `sale_product_no` 定位货架。

### 3.2 `operations_daily_sales_summary`（日度经营汇总读模型 · 策略 A）

| 字段 | 类型 | 必填 | 约束 / 说明 |
|---|---|---|---|
| `id` | `BIGINT UNSIGNED` | 是 | `PK` |
| `stat_date` | `DATE` | 是 | 统计日期（**按北京时间 `Asia/Shanghai` 自然日归集**） |
| `category_id` | `BIGINT UNSIGNED` | 是 | 品类 ID（`0` 表示全品类汇总行） |
| `order_count` | `INT` | 是 | 当日有效下单数 |
| `paid_order_count` | `INT` | 是 | 当日已支付/放行订单数 |
| `order_amount` | `DECIMAL(18,2)` | 是 | 下单总额 |
| `paid_amount` | `DECIMAL(18,2)` | 是 | 实收金额 |
| `refund_amount` | `DECIMAL(18,2)` | 是 | 当日完成退款/调减额 |
| `active_club_count` | `INT` | 是 | 下单活跃俱乐部数 |
| `refreshed_at` | `DATETIME(6)` | 是 | 最近聚合刷新时间（UTC） |

- **索引**：`uk_ops_daily_date_cat (stat_date, category_id)`。

### 3.3 `operations_region_sales_summary`（地区与俱乐部实时数据中心读模型 · 策略 A）

| 字段 | 类型 | 必填 | 约束 / 说明 |
|---|---|---|---|
| `id` | `BIGINT UNSIGNED` | 是 | `PK` |
| `stat_date` | `DATE` | 是 | 统计日期（北京时间） |
| `province_code` | `VARCHAR(12)` | 是 | 省级区划码（未知记 `UNKNOWN`，区分“未知”与“0”） |
| `city_code` | `VARCHAR(12)` | 是 | 市级区划码 |
| `warehouse_id` | `BIGINT UNSIGNED` | 是 | 履约仓库 ID（`0` 表示未分配） |
| `club_id` | `BIGINT UNSIGNED` | 是 | 俱乐部 ID（`0` 表示个人订单汇总） |
| `order_count` | `INT` | 是 | 订单数 |
| `net_sales_amount` | `DECIMAL(18,2)` | 是 | 净成交额（扣减退款与少交调减） |
| `receivable_amount` | `DECIMAL(18,2)` | 是 | 应收挂账额 |
| `received_amount` | `DECIMAL(18,2)` | 是 | 已回款额 |
| `refreshed_at` | `DATETIME(6)` | 是 | 最近刷新时间（UTC） |

- **索引**：`uk_ops_region_dim (stat_date, province_code, city_code, warehouse_id, club_id)`、`idx_ops_region_prov (province_code, stat_date)`、`idx_ops_region_club (club_id, stat_date)`。

## 业务编号与索引

以下表按 [V202612152000](../../mall-application/src/main/resources/db/migration/V202612152000__use_business_keys_only.sql) 的迁移结果列示。仅对下列各表，图中标注“可空”的字段允许 NULL，其余字段不允许 NULL。箭头表示逻辑关联，括号中的多个字段共同定位同一条记录。

| 表名 | 业务编号关联 | 主键以外的索引 |
|---|---|---|
| `operations_user_browse_event` | `sale_product_no` → `catalog_listing.sale_product_no` | `idx_browse_spu_time (spu_id, browsed_at)`<br>`idx_browse_user_time (user_id, browsed_at, id)`<br>`idx_operations_user_browse_event_sale_product_no (sale_product_no)` |
