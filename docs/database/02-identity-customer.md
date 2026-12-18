# 02 · 商城用户与俱乐部管理域（`mall-identity` · `identity_*` + `mall-customer` · `customer_*`）

覆盖管理后台 1207 原型「02 用户列表」「03 俱乐部列表」及小程序「登录、我的、收货地址、俱乐部采购身份与等级权益」。

## 1. 架构与边界说明

- **双模块隔离**：
  - `mall-identity` 负责商城自然人账号（`identity_user`）与微信登录绑定（`identity_wechat_binding`）；
  - `mall-customer` 负责个人地址簿（`customer_user_address`）及俱乐部完整档案体系（`customer_club*` 7 张表）。
- **无跨模块物理外键**：`customer_*` 表中的 `user_id`、`owner_sales_id` 均为 `BIGINT UNSIGNED` 逻辑引用（分别指向 `identity_user.id` 和 `iam_account.id`），由应用层编排校验。
- **核心业务规则对齐**：
  - 同一用户可在 A 俱乐部任负责人、在 B 俱乐部任店长，下单时按所选 `club_id` 核验有效采购角色与短信挑战；
  - 俱乐部累计已购金额按已结清订单归集，负责人或店长变动不重置金额。
  - 停用用户或撤权角色后，历史订单归属和授权依据仍可完整反查。

## 2. 分域 ER 图（10 张表）

```mermaid
erDiagram
    identity_user ||--o{ customer_club_order_access_grant : "grantee_user_no 编号关联"
    identity_user ||--o{ identity_wechat_binding : "微信绑定"
    identity_user ||--o{ customer_user_address : "个人地址簿(逻辑)"
    identity_user ||--o{ customer_club_purchase_role : "担任采购角色(逻辑)"
    customer_club ||--o{ customer_club_purchase_role : "采购授权人员"
    customer_club ||--o{ customer_club_address : "俱乐部常用地址"
    customer_club ||--o{ customer_club_attachment : "资质附件"
    customer_club ||--o{ customer_club_level_change : "等级变更轨迹"
    customer_club_level_rule ||--o{ customer_club_level_change : "依据规则版本"
    customer_club ||--o{ customer_club_order_access_grant : "club_code 历史订单专项授权"

    identity_user {
        bigint id PK
        varchar user_no UK
        varchar display_name
        varchar avatar_key
        varchar verified_phone UK
        varchar status
        datetime last_login_at
        datetime directory_deleted_at
        bigint version
    }

    identity_wechat_binding {
        bigint id PK
        bigint user_id FK
        varchar app_id
        varchar open_id
        varchar union_id
        varchar bind_status
        datetime bound_at
    }

    customer_user_address {
        bigint id PK
        bigint user_id
        varchar receiver_name
        varchar receiver_phone
        varchar province_code
        varchar city_code
        varchar district_code
        varchar detail_address
        tinyint is_default
        bigint version
    }

    customer_club {
        bigint id PK
        varchar club_code UK
        varchar name
        varchar status
        varchar level_code
        decimal total_completed_amount
        varchar province_code
        varchar city_code
        varchar district_code
        varchar detail_address
        varchar invoice_title
        varchar tax_no
        bigint owner_sales_id
        bigint version
    }

    customer_club_purchase_role {
        bigint id PK
        bigint club_id FK
        bigint user_id
        varchar role_type
        varchar member_name
        varchar member_phone
        varchar status
        datetime effective_at
        datetime revoked_at
        bigint version
    }

    customer_club_address {
        bigint id PK
        bigint club_id FK
        varchar receiver_name
        varchar receiver_phone
        varchar province_code
        varchar city_code
        varchar district_code
        varchar detail_address
        tinyint is_default
        tinyint deleted
        bigint version
    }

    customer_club_attachment {
        bigint id PK
        bigint club_id FK
        varchar category
        varchar file_name
        varchar file_key
        tinyint deleted
    }

    customer_club_level_rule {
        bigint id PK
        varchar rule_version UK
        varchar level_code
        varchar level_name
        decimal min_completed_amount
        decimal discount_rate
        varchar status
        datetime effective_at
        bigint version
    }

    customer_club_level_change {
        bigint id PK
        bigint club_id FK
        varchar from_level_code
        varchar to_level_code
        bigint rule_id FK
        varchar change_reason
        decimal snapshot_amount
        datetime occurred_at
    }

    customer_club_order_access_grant {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(64) club_code "授权俱乐部编码，逻辑关联 customer_club.club_code"
        varchar(32) grantee_user_no "被授权用户编号，逻辑关联 identity_user.user_no"
        varchar(32) order_no "销售订单号，逻辑关联 trade_order.order_no，可空"
        varchar(32) grant_scope "授权范围(VIEW_HISTORY/AFTERSALE_PROXY)"
        varchar(32) status "状态(ACTIVE/REVOKED)"
        datetime(6) effective_at "生效时间(UTC)"
        datetime(6) expires_at "授权到期时间(UTC,NULL表示人工撤权前有效)，可空"
        datetime(6) revoked_at "撤权时间(UTC)，可空"
        varchar(255) reason "授权/撤权说明，可空"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        bigint updated_by "BIGINT UNSIGNED，最后修改人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        datetime(6) updated_at "更新时间(UTC)"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }
```

## 3. 核心表设计字典

### 3.1 `identity_user`（商城用户 · 策略 A，保留登录身份）

| 字段 | 类型 | 必填 | 约束 / 说明 |
|---|---|---|---|
| `id` | `BIGINT UNSIGNED` | 是 | `PK` |
| `user_no` | `VARCHAR(32)` | 是 | `UK (user_no)`，用户业务编号，供后台检索与展示 |
| `display_name` | `VARCHAR(128)` | 否 | 昵称/展示名称 |
| `avatar_key` | `VARCHAR(512)` | 否 | 头像对象存储 Key |
| `verified_phone` | `VARCHAR(24)` | 否 | `UK (verified_phone)`，已核验手机号（可空，非空唯一） |
| `status` | `VARCHAR(32)` | 是 | `ACTIVE`（正常）/ `FROZEN`（冻结） |
| `last_login_at` | `DATETIME(6)` | 否 | 最近登录时间（UTC） |
| `directory_deleted_at` | `DATETIME(6)` | 否 | 02 用户管理移除时间（UTC），为空时档案可见 |
| `remark` | `VARCHAR(500)` | 否 | 后台运营备注 |
| 公共列 | — | 是 | `version`、`created_by`、`updated_by`、`created_at`、`updated_at` |

- **索引**：`uk_identity_user_no (user_no)`、`uk_identity_user_phone (verified_phone)`、`idx_identity_user_status (status, created_at, id)`、`idx_identity_user_directory (deleted, directory_deleted_at, created_at, id)`。

**02 用户管理删除档案**

- 先执行 Flyway 迁移 `V202612171455`，再更新后端和管理端。删除功能须在后端节点全部升级后使用，旧版查询无法识别已移除档案。
- `DELETE /api/admin/v1/identity/users/{id}?version={version}` 同时要求 `users` 和 `users.delete`。新权限挂在用户列表下，普通角色须单独授权。成功返回 204，版本无效返回 400，权限不足返回 403，目标不存在或已移除返回 404，版本冲突返回 409。
- 校验当前版本和未移除条件后写入移除时间及操作人，同一事务记录审计。列表、统计、导出、详情及编辑均排除已移除档案，后台不提供恢复入口。
- 保留账号的 `deleted`、`status` 和小程序会话使用的 `version`。不释放手机号或微信绑定，不撤销采购身份，不修改历史单据。

### 3.2 `identity_wechat_binding`（微信绑定 · 策略 A）

| 字段 | 类型 | 必填 | 约束 / 说明 |
|---|---|---|---|
| `id` | `BIGINT UNSIGNED` | 是 | `PK` |
| `user_id` | `BIGINT UNSIGNED` | 是 | 同模块关联 `identity_user.id` |
| `app_id` | `VARCHAR(64)` | 是 | 微信小程序/应用 AppID |
| `open_id` | `VARCHAR(128)` | 是 | `UK (app_id, open_id)` |
| `union_id` | `VARCHAR(128)` | 否 | `IDX (union_id)`，跨应用统一识别 |
| `bind_status` | `VARCHAR(32)` | 是 | `BOUND` / `UNBOUND` |
| `bound_at` | `DATETIME(6)` | 是 | 绑定时间（UTC） |
| 公共列 | — | 是 | `created_at`、`updated_at` |

### 3.3 `customer_club`（俱乐部档案 · 策略 A：禁删仅停用）

| 字段 | 类型 | 必填 | 约束 / 说明 |
|---|---|---|---|
| `id` | `BIGINT UNSIGNED` | 是 | `PK` |
| `club_code` | `VARCHAR(64)` | 是 | `UK (club_code)`，俱乐部业务编号 |
| `coord_code` | `VARCHAR(64)` | 否 | 后台根据地址生成，格式为 `GEO-经度,纬度@服务商`，页面隐藏来源后缀 |
| `name` | `VARCHAR(128)` | 是 | 俱乐部名称 |
| `status` | `VARCHAR(32)` | 是 | `ENABLED` / `DISABLED` |
| `level_code` | `VARCHAR(32)` | 是 | 当前等级编码（如 `NORMAL`/`C`/`B`/`A`） |
| `total_completed_amount` | `DECIMAL(18,2)` | 是 | 默认 `0.00`，俱乐部列表已购金额的最近一次对账快照 |
| `province_code` / `city_code` / `district_code` | `VARCHAR(12)` | 否 | 行政区划国标码（支撑地区数据中心统计） |
| `detail_address` | `VARCHAR(255)` | 否 | 俱乐部经营地址 |
| `invoice_title` / `tax_no` | `VARCHAR(128)` / `VARCHAR(64)` | 否 | 默认开票抬头与税号 |
| `owner_sales_id` | `BIGINT UNSIGNED` | 否 | 归属销售员工 ID（逻辑引用 `iam_account.id`） |
| `remark` | `VARCHAR(500)` | 否 | 备注 |
| 公共列 | — | 是 | `version`、`created_by`、`updated_by`、`created_at`、`updated_at` |

- **索引**：`uk_customer_club_code (club_code)`、`idx_customer_club_sales (owner_sales_id, status, id)`、`idx_customer_club_region (province_code, city_code, id)`、`idx_customer_club_name (name)`。

V202612171519 只修正未修改的初始化规则。原型 C、B、A 分别为满 1,000 元享 9.5 折、满 5,000 元享 8 折、满 10,000 元享 7 折。人工保存的规则继续生效。

每分钟对账一次，每次最多处理 100 家累计金额变化的启用俱乐部。复用列表的 `memberTrade.paid` 条件，按俱乐部编码累计已付款现款订单和已结清账期订单的 `payable_amount`，排除已删除、已取消和已关闭订单。账期订单即使已完结，未结清也不计入。累计金额增长且达到更高门槛时，升至满足条件的最高等级，记录规则 ID 和金额快照。其余情况保留当前等级，包含人工设置的等级。通过档案版本防止多节点重复升级。

### 3.4 `customer_club_purchase_role`（俱乐部采购角色 · 策略 A）

| 字段 | 类型 | 必填 | 约束 / 说明 |
|---|---|---|---|
| `id` | `BIGINT UNSIGNED` | 是 | `PK` |
| `club_id` | `BIGINT UNSIGNED` | 是 | 关联 `customer_club.id` |
| `user_id` | `BIGINT UNSIGNED` | 否 | 逻辑引用 `identity_user.id`（未注册小程序前可空，凭核验手机号首次登录自动关联） |
| `role_type` | `VARCHAR(32)` | 是 | `OWNER`（负责人）/ `MANAGER`（店长） |
| `member_name` | `VARCHAR(80)` | 是 | 人员姓名 |
| `member_phone` | `VARCHAR(24)` | 是 | 登记手机号（下单与接收结算验证码的关键核验依据） |
| `status` | `VARCHAR(32)` | 是 | `ACTIVE` / `REVOKED` |
| `effective_at` / `revoked_at` | `DATETIME(6)` | 是/否 | 生效与撤权时间（UTC） |
| 公共列 | — | 是 | `version`、`created_by`、`updated_by`、`created_at`、`updated_at` |

- **索引**：`idx_club_role_club (club_id, status, role_type)`、`idx_club_role_phone (member_phone, status)`、`idx_club_role_user (user_id, status)`。

### 3.5 其他 5 张附属表摘要

- **`customer_user_address`**（策略 C）：个人收货地址簿，`idx_user_addr_user (user_id, is_default, id)`。
- **`customer_club_address`**（策略 B）：俱乐部常用地址，`idx_club_addr_club (club_id, deleted, is_default, id)`。
- **`customer_club_attachment`**（策略 B）：俱乐部证照/档案附件，`category`（`LICENSE`/`CONTRACT`/`OTHER`）+ `file_key`。
- **`customer_club_level_rule`**（策略 A）：等级规则版本表，`uk_club_level_rule (rule_version, level_code)`、`min_completed_amount`、`discount_rate`、`status`（`DRAFT`/`ACTIVE`/`RETIRED`）。
- **`customer_club_level_change`**（策略 A，只追加）：记录每次等级变化前后、依据 `rule_id` 与当时累计消费快照。
- **`customer_club_order_access_grant`**（策略 A）按 `club_code` 与 `grantee_user_no` 限定历史订单查阅及售后代办权限。`order_no` 可空，具体范围同时受 `grant_scope`、有效期和撤销状态约束。

## 业务编号与索引

以下表按 [V202612152000](../../mall-application/src/main/resources/db/migration/V202612152000__use_business_keys_only.sql) 的迁移结果列示。仅对下列各表，图中标注“可空”的字段允许 NULL，其余字段不允许 NULL。箭头表示逻辑关联，括号中的多个字段共同定位同一条记录。

| 表名 | 业务编号关联 | 主键以外的索引 |
|---|---|---|
| `customer_club_order_access_grant` | `order_no` → `trade_order.order_no`<br>`club_code` → `customer_club.club_code`<br>`grantee_user_no` → `identity_user.user_no` | `idx_club_grant_order (order_no, status)`<br>`idx_club_grant_user (grantee_user_no, club_code, status)`<br>`idx_customer_club_order_access_grant_club_code (club_code)`<br>`idx_customer_club_order_access_grant_grantee_user_no (grantee_user_no)`<br>`idx_customer_club_order_access_grant_order_no (order_no)` |
