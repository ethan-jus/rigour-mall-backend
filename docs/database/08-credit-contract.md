# 08 · 账期额度与电子合同域（`mall-credit` + `mall-contract`）

基于 1207 双端原型（`payment-terms-model.js`、`contract-model.js`、`credit-orders.js`、`account-warning.js`、`handwriting-signature.js`）重构，**补齐旧 HTML 遗漏的俱乐部账期账户、额度占用/释放台账与还款提醒去重表**。

## 1. 核心设计要点

- **账期账户与额度流水**：记录每个俱乐部的授信额度、已占用额度与可用余额，所有占用/释放/结清核销均写不可变流水 `credit_movement` 并按业务号防重。
- **合同模板版本与订单冻结**：`contract_template_version` 管理正文与电子章 PNG 的草稿/生效/退役版本；下单后生成 `contract_order_agreement` 冻结正文、金额与签章文件 Key，一单一份有效生效合同。
- **还款预警与催款去重**：`credit_repayment_reminder` 按 `(order_id, remind_node)` 唯一去重（如到期前 3 天、到期当日、逾期 1 天），对应 `account-warning.js` 与小程序「还款提醒」。

## 2. 分域 ER 图（7 张表）

```mermaid
erDiagram
    credit_account ||--o{ credit_reservation : "订单额度占用"
    credit_account ||--o{ credit_movement : "额度变动流水"
    contract_template_version ||--o{ contract_order_agreement : "依据模板生成"

    credit_payment_term_option {
        bigint id PK
        varchar term_code UK
        varchar term_name
        int credit_days
        tinyint enabled
        bigint version
    }

    credit_risk_policy {
        bigint id PK
        varchar policy_version UK
        int warn_before_days
        int overdue_freeze_days
        decimal default_club_limit
        varchar status
        datetime effective_at
        bigint version
    }

    credit_account {
        bigint id PK
        bigint club_id UK
        decimal credit_limit
        decimal used_amount
        decimal frozen_amount
        varchar status
        bigint version
    }

    credit_reservation {
        bigint id PK
        bigint account_id FK
        bigint order_id UK
        decimal reserved_amount
        decimal released_amount
        varchar status
        bigint version
    }

    credit_movement {
        bigint id PK
        bigint account_id FK
        bigint order_id
        varchar biz_type
        varchar biz_no
        decimal delta_amount
        decimal after_used_amount
        datetime occurred_at
    }

    credit_repayment_reminder {
        bigint id PK
        bigint club_id
        bigint order_id
        varchar remind_node
        date due_date
        decimal unpaid_amount
        varchar channel
        varchar status
        datetime sent_at
    }

    contract_template_version {
        bigint id PK
        varchar template_code
        int version_no
        varchar title
        mediumtext content_html
        varchar seal_image_key
        varchar status
        datetime activated_at
        bigint version
    }

    contract_order_agreement {
        bigint id PK
        varchar contract_no UK
        bigint order_id UK
        bigint club_id
        bigint template_version_id FK
        varchar signer_name
        bigint signer_user_id
        varchar sign_mode
        varchar signature_image_key
        varchar signed_pdf_key
        decimal contract_amount
        int credit_days
        date due_date
        varchar status
        datetime signed_at
        bigint version
    }
```

## 3. 关键索引与删除策略（全为策略 A：金融合同严禁删除）

- `credit_account`：`uk_credit_account_club (club_id)`，乐观锁 `version` 防并发超占额度。
- `credit_movement`：只追加，`uk_credit_move_idem (biz_type, biz_no)` 幂等防重。
- `credit_repayment_reminder`：`uk_credit_remind_dedup (order_id, remind_node)`，保证同一节点不重复骚扰。
- `contract_order_agreement`：`uk_contract_no (contract_no)`、`uk_contract_order (order_id)`、`idx_contract_club (club_id, status, id)`。
