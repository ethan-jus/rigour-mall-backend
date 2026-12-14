# 10 · 小程序首页运营、在售货架、鹰眼设备与公共基础设施域

补齐 1207 原型剩余的全部业务域及架构 V5.0 明确要求的公共基础设施表：
1. **在售货架与促销折扣**（`mall-catalog` 在售侧 · 8 张表：`onsale-editor.js`、`cash-discount.js`、`promo-rules.js`）；
2. **小程序首页运营与后台待办**（`mall-operations` 首页与待办侧 · 5 张表：`banner-model.js`、`home-content-model.js`、`notification-tasks.js`——**纠偏旧 HTML 把 Banner/公告/推荐硬塞 1 张大 JSON 表的反模式**）；
3. **鹰眼设备与续约报修**（`mall-hawk` · 4 张表：`hawk-club-model.js`、`hawk-user-model.js`、`device-management-model.js`）；
4. **公共底座基础设施**（`mall-foundation` · 3 张表：受控文件元数据 `sys_file_object`、渠道回调防重收件箱 `sys_callback_inbox`、事务可靠出箱 `sys_outbox_event`）。

## 1. 分域 ER 图（20 张表）

```mermaid
erDiagram
    catalog_listing ||--o{ catalog_listing_image : "sale_product_no 逻辑关联，在售商品多图"
    catalog_promo_gift_rule ||--o{ catalog_promo_gift_rule_item : "rule_no 逻辑关联，门槛商品或赠品"
    hawk_club_mapping ||--o{ hawk_device_binding : "俱乐部名下设备"
    hawk_device_binding ||--o{ hawk_renewal_order : "设备续约订单"
    hawk_device_binding ||--o{ hawk_device_aftersale : "设备报修售后"

    catalog_listing {
        bigint id PK
        varchar sale_product_no UK
        varchar legacy_sale_product_no UK
        varchar channel_code
        varchar sku_code
        varchar product_code
        bigint sku_id
        bigint spu_id
        varchar display_title
        decimal sale_price
        varchar status
        int sort_order
        datetime published_at
        bigint revision
    }

    catalog_listing_image {
        bigint id PK
        bigint listing_id
        varchar sale_product_no
        varchar file_key
        int sort_order
        tinyint is_cover
    }

    catalog_cash_discount_rule {
        bigint id PK
        varchar rule_code UK
        varchar name
        varchar province_codes_json
        decimal min_order_amount
        decimal discount_rate
        datetime valid_from
        datetime valid_to
        tinyint enabled
        bigint version
    }

    catalog_listing_request {
        bigint id PK
        bigint actor_id
        varchar action
        varchar request_key
        char request_hash
        json result_json
        bigint revision
        bigint created_by
        datetime created_time
        bigint updated_by
        datetime updated_time
        tinyint deleted
    }

    catalog_promo_gift_rule {
        bigint id PK
        varchar rule_no UK
        varchar legacy_rule_no UK
        varchar channel_code
        varchar rule_type
        varchar rule_name
        varchar rule_status
        decimal min_order_amount
        datetime activated_time
        bigint trigger_sku_id
        int trigger_min_qty
        bigint gift_sku_id
        int gift_qty
        datetime valid_from
        datetime valid_to
        tinyint enabled
        bigint revision
        bigint created_by
        datetime created_time
        bigint updated_by
        datetime updated_time
        tinyint deleted
        tinyint default_slot
    }

    catalog_promo_gift_rule_item {
        bigint id PK
        varchar rule_no
        varchar item_role
        varchar sku_code
        int quantity
        varchar unit_mode
        int pack_qty
        bigint revision
        bigint created_by
        datetime created_time
        bigint updated_by
        datetime updated_time
        tinyint deleted
        tinyint active_slot
    }

    catalog_promo_gift_request {
        bigint id PK
        bigint actor_id
        varchar action
        varchar request_key
        char request_hash
        json result_json
        bigint revision
        bigint created_by
        datetime created_time
        bigint updated_by
        datetime updated_time
        tinyint deleted
    }

    operations_banner {
        bigint id PK
        varchar title
        varchar image_key
        varchar target_type
        bigint target_id
        varchar target_url
        int sort_order
        datetime start_at
        datetime end_at
        tinyint enabled
        tinyint deleted
        bigint version
    }

    operations_announcement {
        bigint id PK
        varchar title
        text content
        datetime start_at
        datetime end_at
        tinyint enabled
        tinyint deleted
        bigint version
    }

    operations_hot_recommendation {
        bigint id PK
        bigint listing_id
        varchar mode
        int sales_threshold
        int sort_order
        tinyint enabled
        tinyint deleted
        bigint version
    }

    operations_home_setting {
        bigint id PK
        int banner_interval_sec
        varchar hot_recommend_mode
        int default_sales_threshold
        bigint version
    }

    operations_pending_task {
        bigint id PK
        varchar task_type
        varchar biz_no
        bigint biz_id
        varchar target_role_code
        bigint target_unit_id
        varchar title
        varchar status
        datetime created_at
    }

    hawk_club_mapping {
        bigint id PK
        bigint club_id UK
        varchar hawk_external_club_id UK
        tinyint verified
        bigint version
    }

    hawk_device_binding {
        bigint id PK
        varchar device_sn UK
        bigint club_id
        varchar device_model
        varchar status
        date service_expire_date
        bigint version
    }

    hawk_renewal_order {
        bigint id PK
        varchar renewal_no UK
        bigint device_id FK
        bigint club_id
        bigint user_id
        int renew_months
        decimal payable_amount
        varchar status
        datetime paid_at
        bigint version
    }

    hawk_device_aftersale {
        bigint id PK
        varchar ticket_no UK
        bigint device_id FK
        bigint club_id
        bigint user_id
        varchar fault_desc
        varchar photo_keys_json
        varchar status
        text resolution_summary
        bigint version
    }

    sys_file_object {
        bigint id PK
        varchar file_key UK
        varchar biz_domain
        bigint biz_id
        varchar original_name
        varchar mime_type
        bigint file_size
        bigint uploader_id
        datetime created_at
    }

    sys_callback_inbox {
        bigint id PK
        varchar channel
        varchar event_id
        varchar biz_no
        mediumtext raw_payload
        varchar process_status
        datetime received_at
        datetime processed_at
    }

    catalog_business_sequence {
        bigint id PK
        varchar sequence_code UK
        bigint last_value
        bigint revision
        bigint created_by
        datetime created_time
        bigint updated_by
        datetime updated_time
        tinyint deleted
    }

    sys_outbox_event {
        bigint id PK
        varchar event_type
        varchar aggregate_type
        bigint aggregate_id
        mediumtext payload_json
        varchar status
        int retry_count
        datetime next_retry_at
        datetime created_at
    }
```

## 2. 买赠规则的物理模型

`V202612141646__catalog_promotion_rules.sql` 原地升级规则主表。`V202612141725__catalog_prototype_business_numbers.sql` 按原型调整在售及买赠编号，明细、已保存幂等回执同步更新。旧编号保留在各自的唯一别名列，历史订单赠品继续通过内部规则 ID 指向原记录。相关表统一使用 `revision`、`created_by`、`created_time`、`updated_by`、`updated_time`、`deleted`。

| 表 | 约束和业务粒度 |
|---|---|
| `catalog_promo_gift_rule` | `rule_no` 是稳定业务编号。唯一键 `(channel_code, default_slot)` 限定每个销售渠道只有一条有效默认满额赠。金额门槛以人民币元保存，默认满额赠必须大于零。 |
| `catalog_promo_gift_rule_item` | 通过 `rule_no` 逻辑关联规则，`sku_code` 逻辑关联商品主档规格，均使用业务编码。唯一键 `(rule_no, item_role, active_slot)` 保障每规则每角色最多一条有效明细。普通规则配置 `CONDITION` 和 `GIFT`，默认满额赠只配置 `GIFT`。整箱明细保存配置时的 `pack_qty`，按件时为 1。 |
| `catalog_promo_gift_request` | 唯一键 `(actor_id, action, request_key)`。业务操作、规范化请求摘要与可重放结果在同一事务落库。操作员逻辑关联 `iam_account.id`。 |
| `catalog_business_sequence` | 每种编号占一行，`sequence_code` 唯一。`LISTING` 支持单条新增和按批预领，`PRODUCT_GIFT` 为普通买赠顺序分配。已分配流水允许因失败留空号。 |

普通规则新增后为 `DRAFT`，编辑保持当前状态。默认满额赠保存后为 `DRAFT`，手动启用后为 `ACTIVE`，关闭后为 `DISABLED` 并保留配置。只有从未生效且没有历史引用的普通规则可逻辑删除。更新替换的商品明细留存原行和箱规。

## 3. 其他约束说明

- **首页结构化拆表**：`operations_banner`、`operations_announcement`、`operations_hot_recommendation` 独立建表，直接对应管理后台增删改查、排序与上海时间排期（`start_at`/`end_at` 入库转 UTC）；发布变更时失效 Redis 首页缓存。
- **公共基础设施三剑客**：
  - `sys_file_object`：统一管理全系统受控附件元数据，下载时强制校验业务单据归属权后签发短时地址；
  - `sys_callback_inbox`：`uk_inbox_channel_event (channel, event_id)`，支付/签约/物流回调先验签落表去重，再推进业务状态；
  - `sys_outbox_event`：与业务状态在同一数据库事务提交，解决跨系统同步（库存同步/鹰眼续约/看板聚合/短信发送）的最终一致性问题。
