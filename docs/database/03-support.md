# 03 · 客户服务域（`mall-support` · `support_*`）

覆盖管理后台 1207 原型「02B 客户服务」（工单列表/详情/接单/分配/回复与内部备注/处理结果、常见问题 FAQ、客服设置）以及小程序「在线客服与工单」。

> **纠偏说明**：12月11日旧 ER 合辑完全缺失 `support_*` 表且误写“FAQ 本期排除”；本次结合 1207 原型（`customer-service-model.js`）与接口需求完整补齐 **5 张表**，并将存量 `support_faq` 主键由 `CHAR(36)` 统一重整为 `BIGINT UNSIGNED`。

V202612171745 新增客服写入幂等记录，同时扩展工单的公开版本和客服设置。

## 1. 分域 ER 图（6 张表）

```mermaid
erDiagram
    support_ticket ||--o{ support_ticket_message : "消息与内部备注"
    support_ticket_message ||--o{ support_ticket_attachment : "消息附件"

    support_faq {
        bigint id PK
        varchar faq_type
        varchar category
        varchar question
        text answer
        int sort_order
        tinyint enabled
        tinyint deleted
        bigint version
    }

    support_ticket {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(32) ticket_no UK "工单编号"
        bigint user_id "BIGINT UNSIGNED，提交用户ID(逻辑引用identity_user.id)"
        bigint club_id "BIGINT UNSIGNED，所属俱乐部ID(逻辑引用customer_club.id)，可空"
        varchar(32) order_no "销售订单号，逻辑关联 trade_order.order_no，可空"
        varchar(40) category "工单分类"
        varchar(16) priority "优先级(LOW/NORMAL/HIGH/URGENT)"
        varchar(200) subject "工单标题"
        varchar(32) status "状态(OPEN/IN_PROGRESS/PENDING_CONFIRM/RESOLVED/CLOSED)"
        bigint assignee_id "BIGINT UNSIGNED，受理客服员工ID(逻辑引用iam_account.id)，可空"
        bigint public_version
        datetime public_updated_at
        datetime result_at
        text resolution_summary "处理结果摘要，可空"
        datetime(6) resolved_at "解决时间(UTC)，可空"
        datetime(6) closed_at "关闭时间(UTC)，可空"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        bigint updated_by "BIGINT UNSIGNED，最后修改人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        datetime(6) updated_at "更新时间(UTC)"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    support_ticket_message {
        bigint id PK
        bigint ticket_id FK
        varchar sender_type
        bigint sender_id
        varchar sender_name
        varchar message_kind
        varchar visibility
        text content
        datetime created_at
    }

    support_ticket_attachment {
        bigint id PK
        bigint ticket_id FK
        bigint message_id FK
        varchar file_name
        varchar file_key
        varchar mime_type
        bigint file_size
        datetime created_at
    }

    support_request {
        bigint id PK
        varchar actor_type
        bigint actor_id
        varchar request_key
        char fingerprint
        bigint target_id
        varchar action_code
    }

    support_setting {
        varchar nickname
        tinyint online
        varchar response_note
        bigint id PK
        varchar service_hours
        varchar hotline_phone
        varchar wechat_contact
        varchar welcome_message
        int quick_faq_limit
        int auto_close_hours
        bigint version
    }
```

## 2. 核心表设计字典

### 2.1 `support_faq`（常见问题知识库 · 策略 B：受控逻辑删除）

| 字段 | 类型 | 必填 | 约束 / 说明 |
|---|---|---|---|
| `id` | `BIGINT UNSIGNED` | 是 | `PK` |
| `faq_type` | `VARCHAR(32)` | 是 | `NORMAL`（普通 FAQ）/ `QUICK`（快捷 FAQ，上限由 `support_setting.quick_faq_limit` 控制，默认 3） |
| `category` | `VARCHAR(40)` | 是 | 分类（如 `订单与支付`/`物流与发货`/`售后问题`/`发票问题`/`俱乐部等级`/`其他问题`） |
| `question` | `VARCHAR(200)` | 是 | 问题标题 |
| `answer` | `TEXT` | 是 | 回答正文 |
| `sort_order` | `INT` | 是 | 默认 `0`，数值越小越靠前 |
| `enabled` | `TINYINT(1)` | 是 | 默认 `1`；小程序仅查询 `deleted = 0 AND enabled = 1` |
| `deleted` | `TINYINT(1)` | 是 | 默认 `0` |
| 公共列 | — | 是 | `version`、`created_by`、`updated_by`、`created_at`、`updated_at` |

- **索引**：`idx_support_faq_published (deleted, enabled, faq_type, sort_order, id)`。

### 2.2 `support_ticket`（客服工单主表 · 策略 A：禁删）

| 字段 | 类型 | 必填 | 约束 / 说明 |
|---|---|---|---|
| `id` | `BIGINT UNSIGNED` | 是 | `PK` |
| `ticket_no` | `VARCHAR(32)` | 是 | `UK (ticket_no)`，工单编号 |
| `user_id` | `BIGINT UNSIGNED` | 是 | 逻辑引用 `identity_user.id`（提交人） |
| `club_id` | `BIGINT UNSIGNED` | 否 | 逻辑引用 `customer_club.id`（俱乐部订单咨询时填充） |
| `order_no` | `VARCHAR(32)` | 否 | 经授权核验的订单编号，逻辑引用 `trade_order.order_no` |
| `category` | `VARCHAR(40)` | 是 | 工单分类 |
| `priority` | `VARCHAR(16)` | 是 | `LOW` / `NORMAL` / `HIGH` / `URGENT` |
| `subject` | `VARCHAR(200)` | 是 | 工单标题 |
| `status` | `VARCHAR(32)` | 是 | `OPEN`（待受理）→ `IN_PROGRESS`（处理中）→ `PENDING_CONFIRM`（待客户确认）→ `RESOLVED`（已解决）/ `CLOSED`（已关闭），支持从已解决重新打开 |
| `assignee_id` | `BIGINT UNSIGNED` | 否 | 当前受理客服 ID（逻辑引用 `iam_account.id`） |
| `public_version`、`public_updated_at` | `BIGINT UNSIGNED`、`DATETIME(6)` | 是 | 内部备注不改变客户可见版本和更新时间 |
| `result_at` | `DATETIME(6)` | 否 | 最后提交结果时间，区别于客户确认时间 |
| `resolution_summary` | `TEXT` | 否 | 客服提交的处理结果摘要 |
| `resolved_at` / `closed_at` | `DATETIME(6)` | 否 | 解决与关闭时间（UTC） |
| `version` | `BIGINT UNSIGNED` | 是 | 乐观锁版本号 |
| `created_by` | `BIGINT UNSIGNED` | 否 | 创建人员工ID |
| `updated_by` | `BIGINT UNSIGNED` | 否 | 最后修改人员工ID |
| `created_at` | `DATETIME(6)` | 是 | 创建时间(UTC) |
| `updated_at` | `DATETIME(6)` | 是 | 更新时间(UTC) |
| `deleted` | `TINYINT(1)` | 是 | 逻辑删除标志，0有效、1已删除 |

- 按 `order_no` 定位订单相关工单，用户和受理人维度的索引仍按各自账号查询。

### 2.3 `support_ticket_message` & `support_ticket_attachment`（只追加 · 策略 A）

- **`support_ticket_message`**：
  - `visibility`（`VARCHAR(16)`）：`PUBLIC`（客户与客服可见）/ `INTERNAL`（内部备注，**小程序端查询必须硬编码 `visibility = 'PUBLIC'`，独立投影 DTO 防泄漏**）；
  - `message_kind` 区分 MESSAGE、NOTE、RESULT、CONFIRMATION、REOPEN，`sender_name` 最长 200 字。
  - `sender_type`（`VARCHAR(16)`）：`CUSTOMER` / `STAFF` / `SYSTEM`；
  - 索引：`idx_ticket_msg_ticket (ticket_id, visibility, id)`。
- **`support_ticket_attachment`**：关联 `ticket_id`、`message_id`，保存 `file_key`（受控对象存储 Key，下载时校验工单归属权）。

### 2.4 `support_setting`（客服接待设置 · 策略 A，单行配置表）

- 保存服务时段、客服电话、微信联系方式、默认欢迎语、快捷 FAQ 上限（默认 `3`）、待确认自动关闭小时数及乐观锁 `version`。

- `nickname` 最长 40 字，`online` 是手动展示状态，`service_hours` 按 HH:mm - HH:mm 保存。热线最多 60 字，欢迎语及 `response_note` 各最多 1000 字。预留的自动关闭字段暂不执行。

### 2.5 `support_request`（写入重试记录）

以 `actor_type/actor_id/request_key` 联合唯一。写入操作类型、目标 ID 和参数摘要，和业务更新同事务提交。冲突时加锁检查摘要，重试返回原目标 ID，不重复追加消息。无消息明文。

## 业务编号与索引

以下表按 [V202612152000](../../mall-application/src/main/resources/db/migration/V202612152000__use_business_keys_only.sql) 的迁移结果列示。仅对下列各表，图中标注“可空”的字段允许 NULL，其余字段不允许 NULL。箭头表示逻辑关联，括号中的多个字段共同定位同一条记录。

| 表名 | 业务编号关联 | 主键以外的索引 |
|---|---|---|
| `support_ticket` | `order_no` → `trade_order.order_no` | 唯一 `uk_support_ticket_ticket_no (ticket_no)`<br>`idx_support_ticket_assignee (assignee_id, status, id)`<br>`idx_support_ticket_order_no (order_no)`<br>`idx_support_ticket_status (status, priority, updated_at, id)`<br>`idx_support_ticket_user (user_id, status, id)` |
