# 10 · 小程序首页运营、在售货架、鹰眼设备与公共基础设施域

补齐 1207 原型剩余的全部业务域及架构 V5.0 明确要求的公共基础设施表：
1. **在售货架与促销折扣**（`mall-catalog` 在售侧 · 8 张表：`onsale-editor.js`、`cash-discount.js`、`promo-rules.js`）；
2. **小程序首页运营与后台待办**（`mall-operations` 首页与待办侧 · 5 张表：`banner-model.js`、`home-content-model.js`、`notification-tasks.js`——**纠偏旧 HTML 把 Banner/公告/推荐硬塞 1 张大 JSON 表的反模式**）；
3. **鹰眼设备与续约报修**（`mall-hawk` · 4 张表：`hawk-club-model.js`、`hawk-user-model.js`、`device-management-model.js`）；
4. **公共底座基础设施**（`mall-foundation` · 3 张表：受控文件元数据 `sys_file_object`、渠道回调防重收件箱 `sys_callback_inbox`、事务可靠出箱 `sys_outbox_event`）。

## 1. 分域 ER 图（20 张表）

```mermaid
erDiagram
    catalog_listing ||--o{ operations_hot_recommendation : "sale_product_no 推荐商品"
    catalog_listing ||--o{ catalog_listing_image : "sale_product_no 逻辑关联，在售商品多图"
    catalog_promo_gift_rule ||--o{ catalog_promo_gift_rule_item : "rule_no 逻辑关联，门槛商品或赠品"
    hawk_club_mapping ||--o{ hawk_device_binding : "俱乐部名下设备"
    hawk_device_binding ||--o{ hawk_renewal_order : "设备续约订单"
    hawk_device_binding ||--o{ hawk_device_aftersale : "设备报修售后"

    catalog_listing {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(40) sale_product_no UK "在售商品编号"
        varchar(64) product_code "商品编码，逻辑关联 catalog_spu.code"
        varchar(64) sku_code "SKU 编码，逻辑关联 catalog_sku.sku_code"
        varchar(24) channel_code "销售渠道编码"
        varchar(200) display_title "小程序展示标题"
        decimal sale_price "DECIMAL(18,2)，在售标价"
        varchar(12) sale_unit_mode "本货架售卖单位(SINGLE单个/CASE整箱)"
        int box_qty "每箱基础件数"
        int case_pack_qty "货架整箱包含的基础件数，旧记录为空时沿用 SKU 默认箱规，可空"
        varchar(32) status "货架状态(PENDING/ON_SALE/OFF_SHELF)"
        text description "在售商品描述"
        int sort_order "排序值"
        datetime(6) first_published_at "首次发布时间(UTC)，可空"
        datetime(6) published_at "发布时间(UTC)，可空"
        datetime(6) off_shelf_at "最近停售时间(UTC)，可空"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        bigint updated_by "BIGINT UNSIGNED，最后修改人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        datetime(6) updated_at "更新时间(UTC)"
        tinyint(1) deleted "未发布草稿受控删除标记"
        tinyint active_flag "有效货架唯一键标记，已删除草稿不占用渠道与SKU组合，可空"
        varchar(40) legacy_sale_product_no UK "迁移前的在售编号，旧链接及写入重试时兼容，可空"
        varchar(40) previous_sale_product_no UK "改为单一毫秒在售编号前使用的带流水后缀编号，可空"
    }

    catalog_listing_image {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(40) sale_product_no "关联货架业务编号，逻辑关联 catalog_listing.sale_product_no"
        json file_ref "商品图片引用，file_key 为公桶对象键，url 为公开访问地址，历史地址未知时为空串"
        int sort_order "排序值"
        tinyint(1) is_cover "是否主图"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        bigint updated_by "BIGINT UNSIGNED，更新人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        datetime(6) updated_at "更新时间(UTC)"
        tinyint(1) deleted "图片删除标记"
    }

    catalog_cash_discount_rule {
        bigint id PK "BIGINT UNSIGNED，规则主键"
        varchar(64) rule_code UK "服务端生成 CD 加正数主键"
        varchar(120) name "规则名称"
        json province_codes_json "适用省份，空表示全国"
        decimal min_order_amount "DECIMAL(18,2)，折前商品金额门槛，元"
        decimal discount_rate "DECIMAL(10,4)，历史留档，新行默认 1，不参与计价"
        datetime(6) valid_from "授权开始时间，UTC，含起点"
        datetime(6) valid_to "授权截止时间，UTC，不含终点，历史长期规则可空"
        tinyint(1) enabled "启用标记，新建默认 0"
        bigint version "BIGINT UNSIGNED，乐观锁版本"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        bigint updated_by "BIGINT UNSIGNED，更新人员工ID，可空"
        datetime(6) created_at "创建时间，UTC"
        datetime(6) updated_at "更新时间，UTC"
        int sales_min_rate_bps "最低折扣基点，历史未授权可空"
        int sales_max_rate_bps "最高折扣基点，历史未授权可空"
        json city_codes_json "适用城市，空表示所选省份全部城市"
        tinyint(1) deleted "逻辑删除标记"
    }

    catalog_listing_request {
        bigint id PK
        bigint actor_id
        varchar action
        varchar request_key
        char request_hash
        json result_json
        bigint version
        bigint created_by
        datetime created_at
        bigint updated_by
        datetime updated_at
        tinyint deleted
    }

    catalog_promo_gift_rule {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(64) rule_no UK "稳定的促销规则编号"
        varchar(24) channel_code "销售渠道编码"
        varchar(16) rule_type "类型(PRODUCT_GIFT商品买赠/DEFAULT_GIFT默认满额赠)"
        varchar(120) rule_name "促销规则名称"
        varchar(16) rule_status "状态(DRAFT未生效/ACTIVE已生效/DISABLED已停用)"
        decimal min_order_amount "DECIMAL(21,4)，折前订单金额门槛（人民币元）"
        datetime(6) activated_time "最近生效时间(UTC)，可空"
        varchar(64) trigger_sku_code "原触发商品规格编码，逻辑关联 catalog_sku.sku_code，可空"
        int trigger_min_qty "旧触发最低件数，仅保留历史值，可空"
        varchar(64) gift_sku_code "原赠品规格编码，逻辑关联 catalog_sku.sku_code，可空"
        int gift_qty "旧赠送件数，仅保留历史值，可空"
        datetime(6) valid_from "原定时规则的生效时间(UTC)，可空"
        datetime(6) valid_to "生效截止时间(UTC)，可空"
        tinyint(1) enabled "启用标记"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        bigint updated_by "BIGINT UNSIGNED，最后修改人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        datetime(6) updated_at "更新时间(UTC)"
        tinyint(1) deleted "逻辑删除标志(1已删除、0有效)"
        tinyint default_slot "每渠道唯一的有效默认配置，可空"
        varchar(64) legacy_rule_no UK "迁移前的促销规则编号，旧链接及写入重试时兼容，可空"
    }

    catalog_promo_gift_rule_item {
        bigint id PK
        varchar rule_no
        varchar item_role
        varchar sku_code
        int quantity
        varchar unit_mode
        int pack_qty
        bigint version
        bigint created_by
        datetime created_at
        bigint updated_by
        datetime updated_at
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
        bigint version
        bigint created_by
        datetime created_at
        bigint updated_by
        datetime updated_at
        tinyint deleted
    }

    operations_banner {
        bigint id PK
        varchar title
        varchar subtitle
        mediumtext content
        bigint image_file_id
        varchar category_code
        varchar sale_product_no
        datetime first_enabled_at
        binary create_request_key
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
        varchar status
        datetime first_published_at
        binary create_request_key
        tinyint deleted
        bigint version
    }

    operations_hot_recommendation {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(40) sale_product_no "在售商品编号，逻辑关联 catalog_listing.sale_product_no"
        varchar(24) mode "记录类型(MANUAL手动推荐/THRESHOLD单品阈值)"
        int sales_threshold "入榜销量阈值"
        int sort_order "展示排位"
        int row_no "手动热销排号（从1开始）"
        tinyint position "手动热销每排位置（1左/2右）"
        datetime(6) start_at "展示开始时间(UTC)"
        datetime(6) end_at "展示结束时间(UTC)"
        tinyint(1) enabled "生效标记"
        datetime(6) first_enabled_at "首次确认生效时间(UTC)，历史未知为空"
        binary create_request_key "员工新增请求防重键（UUID）"
        tinyint(1) deleted "逻辑删除标记(1已删/0未删)"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        bigint updated_by "BIGINT UNSIGNED，最后修改人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        datetime(6) updated_at "更新时间(UTC)"
    }

    operations_home_setting {
        bigint id PK
        int banner_interval_sec
        varchar hot_recommend_mode
        int default_sales_threshold
        tinyint deleted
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
        bigint version
        bigint created_by
        datetime created_at
        bigint updated_by
        datetime updated_at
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

`V202612141646__catalog_promotion_rules.sql` 原地升级规则主表。`V202612141725__catalog_prototype_business_numbers.sql` 按原型调整在售及买赠编号，明细、已保存幂等回执同步更新。旧编号保留在各自的唯一别名列，历史订单赠品按 `rule_no` 追溯原规则，按 `sku_code` 识别赠品规格。`V202612151600` 原位将旧审计字段改为 `version`、`created_by`、`created_at`、`updated_by`、`updated_at`、`deleted`，保留原值。

| 表 | 约束和业务粒度 |
|---|---|
| `catalog_listing` | 新生成 `ZS + 货架主键`。删除草稿前检查订单实购行及历史别名引用。 |
| `catalog_cash_discount_rule` | 新生成 `CD + 规则主键`。单条规则定义同一有效期、折前门槛和地区下的销售手动改价范围，见[销售折扣授权](#销售折扣授权)。 |
| `catalog_promo_gift_rule` | `rule_no` 新建普通规则用 `MZ + 规则主键`，小程序默认满额赠固定 `PR-DEFAULT-MINI_PROGRAM`。唯一键 `(channel_code, default_slot)` 限定每个销售渠道只有一条有效默认满额赠。金额门槛以人民币元保存，默认满额赠必须大于零。 |
| `catalog_promo_gift_rule_item` | 通过 `rule_no` 逻辑关联规则，`sku_code` 逻辑关联商品主档规格，均使用业务编码。唯一键 `(rule_no, item_role, active_slot)` 保障每规则每角色最多一条有效明细。普通规则配置 `CONDITION` 和 `GIFT`，默认满额赠只配置 `GIFT`。整箱明细保存配置时的 `pack_qty`，按件时为 1。 |
| `catalog_promo_gift_request` | 唯一键 `(actor_id, action, request_key)`。业务操作、规范化请求摘要与可重放结果在同一事务落库。操作员逻辑关联 `iam_account.id`。 |
| `catalog_business_sequence` | 仅保留历史流水。新建、批量及导入均从服务端分配的记录主键生成业务号，不再预领号段。 |

普通规则新增后为 `DRAFT`，编辑保持当前状态。默认满额赠保存后为 `DRAFT`，手动启用后为 `ACTIVE`，关闭后为 `DISABLED` 并保留配置。只有从未生效且没有历史引用的普通规则可逻辑删除。更新替换的商品明细留存原行和箱规。

### 销售折扣授权

[销售折扣授权迁移](../../mall-application/src/main/resources/db/migration/V202612191355__cash_rule_sales_authorization.sql)保留历史记录。每条规则按 `uk_catalog_cash_discount_rule_rule_code` 唯一，按 `idx_cash_disc_valid(enabled, valid_from, valid_to)` 筛选。规则停用或逻辑删除后，`trade_order_price_version.sales_rule_code` 仍指向原业务号。成交金额按订单价格版本读取。

- 新建默认停用。新授权必须有正数门槛和晚于开始时间的截止时间。上下限均必填且下限不高于上限，取 1000 至 10000 的整数基点，每 100 基点一档。9.1 折存 9100。省市归属、有效时段、适用订单和操作权限由服务端复核。
- `chk_cash_rule_sales_range` 约束区间、步长、门槛及期限，兼容迁移时指定旧主键原有的双空范围、零门槛或长期有效条件。双空范围不提供任何档位。新授权不沿用这些例外。
- `chk_cash_rule_archived_rate` 将新行的 `discount_rate` 固定为 1.0000，原有其他倍率只按原主键留档。业务端不读写该列。下单现金估价从[基础现金折扣](08-credit-contract.md)和适用的俱乐部等级优惠择优，独立于销售授权。

## 3. 其他约束说明

- **首页配置**按 Banner、公告和热销分别维护，共用 `operations_home_setting` 单例。[Banner 配置](../architecture/首页Banner.md)采用上海排期、UTC 存储和左闭右开区间，实时查询公开目录及图片归属，不使用首页 Redis 缓存；旧 `target_id` 和 `target_url` 仅保留兼容结构。[公告与热销](../architecture/首页公告与热销.md)同样实时判断排期，公告发布状态与展示阶段分离，热销按模式使用手动两列排位或成交订单数阈值，不保存统计快照。
- **公共基础设施三剑客**：
  - `sys_file_object`：统一管理全系统受控附件元数据，下载时强制校验业务单据归属权后签发短时地址；
  - `sys_callback_inbox`：`uk_inbox_channel_event (channel, event_id)`，支付/签约/物流回调先验签落表去重，再推进业务状态；
  - `sys_outbox_event`：与业务状态在同一数据库事务提交，解决跨系统同步（库存同步/鹰眼续约/看板聚合/短信发送）的最终一致性问题。

## 业务编号与索引

以下表按 [V202612152000](../../mall-application/src/main/resources/db/migration/V202612152000__use_business_keys_only.sql) 的迁移结果列示。仅对下列各表，图中标注“可空”的字段允许 NULL，其余字段不允许 NULL。箭头表示逻辑关联，括号中的多个字段共同定位同一条记录。

| 表名 | 业务编号关联 | 主键以外的索引 |
|---|---|---|
| `catalog_listing` | `sku_code` → `catalog_sku.sku_code`<br>`product_code` → `catalog_spu.code` | 唯一 `uk_listing_channel_sku (channel_code, sku_code, active_flag)`<br>唯一 `uk_listing_legacy_sale_product_no (legacy_sale_product_no)`<br>唯一 `uk_listing_previous_sale_product_no (previous_sale_product_no)`<br>唯一 `uk_listing_sale_product_no (sale_product_no)`<br>`idx_listing_channel_recent (channel_code, deleted, updated_at, id)`<br>`idx_listing_channel_status (channel_code, deleted, status, sort_order, id)`<br>`idx_listing_product_code (product_code, sku_code)` |
| `catalog_listing_image` | `sale_product_no` → `catalog_listing.sale_product_no` | `idx_listing_img_lid (sale_product_no, sort_order)`<br>`idx_listing_img_listing_no (sale_product_no, deleted, sort_order, id)` |
| `catalog_promo_gift_rule` | `trigger_sku_code` → `catalog_sku.sku_code`<br>`gift_sku_code` → `catalog_sku.sku_code` | 唯一 `uk_promotion_channel_default (channel_code, default_slot)`<br>唯一 `uk_promotion_legacy_rule_no (legacy_rule_no)`<br>唯一 `uk_promotion_rule_no (rule_no)`<br>`idx_catalog_promo_gift_rule_gift_sku_code (gift_sku_code)`<br>`idx_catalog_promo_gift_rule_trigger_sku_code (trigger_sku_code)`<br>`idx_promo_gift_sku (enabled, trigger_sku_code, valid_from)`<br>`idx_promotion_channel_status (channel_code, rule_type, deleted, rule_status, updated_at, id)`<br>`idx_promotion_channel_updated (channel_code, rule_type, deleted, updated_at, id)` |
| `operations_announcement` | 状态 `PENDING/PUBLISHED/OFFLINE`，`enabled` 与 `PUBLISHED` 同步，任意状态编辑后回到草稿。 | 唯一 `uk_ops_notice_create (created_by, create_request_key)`<br>`idx_ops_notice_admin (deleted, id)` |
| `operations_hot_recommendation` | `sale_product_no` → `catalog_listing.sale_product_no`。`MANUAL` 存手动排位和排期，`THRESHOLD` 每个货架仅一条有效阈值。 | `idx_operations_hot_recommendation_sale_product_no (sale_product_no)`<br>`idx_ops_hot_active (deleted, enabled, mode, sort_order)`<br>唯一 `uk_ops_hot_create (created_by, create_request_key)`<br>`idx_ops_hot_schedule (deleted, mode, enabled, row_no, position, start_at)`<br>唯一 `uk_ops_hot_threshold ((IF(deleted = 0 AND mode = 'THRESHOLD', sale_product_no, NULL)))` |
