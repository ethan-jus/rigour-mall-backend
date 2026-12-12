# 03 · 客户服务域（`mall-support` · `support_*`）

覆盖管理后台 1207 原型「02B 客户服务」（工单列表/详情/接单/分配/回复与内部备注/处理结果、常见问题 FAQ、客服设置）以及小程序「在线客服与工单」。

> **纠偏说明**：12月11日旧 ER 合辑完全缺失 `support_*` 表且误写“FAQ 本期排除”；本次结合 1207 原型（`customer-service-model.js`）与接口需求完整补齐 **5 张表**，并将存量 `support_faq` 主键由 `CHAR(36)` 统一重整为 `BIGINT UNSIGNED`。

## 1. 分域 ER 图（5 张表）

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
        bigint id PK
        varchar ticket_no UK
        bigint user_id
        bigint club_id
        bigint order_id
        varchar category
        varchar priority
        varchar subject
        varchar status
        bigint assignee_id
        text resolution_summary
        datetime resolved_at
        datetime closed_at
        bigint version
    }

    support_ticket_message {
        bigint id PK
        bigint ticket_id FK
        varchar sender_type
        bigint sender_id
        varchar sender_name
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

    support_setting {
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
| `order_id` | `BIGINT UNSIGNED` | 否 | 逻辑引用 `trade_order.id`（仅保存经授权核验的订单引用） |
| `category` | `VARCHAR(40)` | 是 | 工单分类 |
| `priority` | `VARCHAR(16)` | 是 | `LOW` / `NORMAL` / `HIGH` / `URGENT` |
| `subject` | `VARCHAR(200)` | 是 | 工单标题 |
| `status` | `VARCHAR(32)` | 是 | `OPEN`（待受理）→ `IN_PROGRESS`（处理中）→ `PENDING_CONFIRM`（待客户确认）→ `RESOLVED`（已解决）/ `CLOSED`（已关闭），支持从已解决重新打开 |
| `assignee_id` | `BIGINT UNSIGNED` | 否 | 当前受理客服 ID（逻辑引用 `iam_account.id`） |
| `resolution_summary` | `TEXT` | 否 | 客服提交的处理结果摘要 |
| `resolved_at` / `closed_at` | `DATETIME(6)` | 否 | 解决与关闭时间（UTC） |
| 公共列 | — | 是 | `version`、`created_by`、`updated_by`、`created_at`、`updated_at` |

- **索引**：`uk_support_ticket_no (ticket_no)`、`idx_support_ticket_user (user_id, status, id)`、`idx_support_ticket_assignee (assignee_id, status, id)`、`idx_support_ticket_status (status, priority, updated_at, id)`。

### 2.3 `support_ticket_message` & `support_ticket_attachment`（只追加 · 策略 A）

- **`support_ticket_message`**：
  - `visibility`（`VARCHAR(16)`）：`PUBLIC`（客户与客服可见）/ `INTERNAL`（内部备注，**小程序端查询必须硬编码 `visibility = 'PUBLIC'`，独立投影 DTO 防泄漏**）；
  - `sender_type`（`VARCHAR(16)`）：`CUSTOMER` / `STAFF` / `SYSTEM`；
  - 索引：`idx_ticket_msg_ticket (ticket_id, visibility, id)`。
- **`support_ticket_attachment`**：关联 `ticket_id`、`message_id`，保存 `file_key`（受控对象存储 Key，下载时校验工单归属权）。

### 2.4 `support_setting`（客服接待设置 · 策略 A，单行配置表）

- 保存服务时段、客服电话、微信联系方式、默认欢迎语、快捷 FAQ 上限（默认 `3`）、待确认自动关闭小时数及乐观锁 `version`。
