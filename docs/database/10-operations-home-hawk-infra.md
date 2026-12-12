# 10 · 小程序首页运营、在售货架、鹰眼设备与公共基础设施域

补齐 1207 原型剩余的全部业务域及架构 V5.0 明确要求的公共基础设施表：
1. **在售货架与促销折扣**（`mall-catalog` 在售侧 · 4 张表：`onsale-editor.js`、`cash-discount.js`、`promo-rules.js`）；
2. **小程序首页运营与后台待办**（`mall-operations` 首页与待办侧 · 5 张表：`banner-model.js`、`home-content-model.js`、`notification-tasks.js`——**纠偏旧 HTML 把 Banner/公告/推荐硬塞 1 张大 JSON 表的反模式**）；
3. **鹰眼设备与续约报修**（`mall-hawk` · 4 张表：`hawk-club-model.js`、`hawk-user-model.js`、`device-management-model.js`）；
4. **公共底座基础设施**（`mall-foundation` · 3 张表：受控文件元数据 `sys_file_object`、渠道回调防重收件箱 `sys_callback_inbox`、事务可靠出箱 `sys_outbox_event`）。

## 1. 分域 ER 图（16 张表）

```mermaid
erDiagram
    catalog_listing ||--o{ catalog_listing_image : "在售商品多图"
    hawk_club_mapping ||--o{ hawk_device_binding : "俱乐部名下设备"
    hawk_device_binding ||--o{ hawk_renewal_order : "设备续约订单"
    hawk_device_binding ||--o{ hawk_device_aftersale : "设备报修售后"

    catalog_listing {
        bigint id PK
        bigint sku_id UK
        bigint spu_id
        varchar display_title
        decimal sale_price
        varchar status
        int sort_order
        datetime published_at
        bigint version
    }

    catalog_listing_image {
        bigint id PK
        bigint listing_id FK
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

    catalog_promo_gift_rule {
        bigint id PK
        varchar rule_code UK
        varchar name
        bigint trigger_sku_id
        int trigger_min_qty
        bigint gift_sku_id
        int gift_qty
        datetime valid_from
        datetime valid_to
        tinyint enabled
        bigint version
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

## 2. 关键约束说明

- **首页结构化拆表**：`operations_banner`、`operations_announcement`、`operations_hot_recommendation` 独立建表，直接对应管理后台增删改查、排序与上海时间排期（`start_at`/`end_at` 入库转 UTC）；发布变更时失效 Redis 首页缓存。
- **公共基础设施三剑客**：
  - `sys_file_object`：统一管理全系统受控附件元数据，下载时强制校验业务单据归属权后签发短时地址；
  - `sys_callback_inbox`：`uk_inbox_channel_event (channel, event_id)`，支付/签约/物流回调先验签落表去重，再推进业务状态；
  - `sys_outbox_event`：与业务状态在同一数据库事务提交，解决跨系统同步（库存同步/鹰眼续约/看板聚合/短信发送）的最终一致性问题。
