# 08 · 账期额度与电子合同域（`mall-credit` + `mall-contract`）

基于 1207 双端原型（`payment-terms-model.js`、`contract-model.js`、`credit-orders.js`、`account-warning.js`、`handwriting-signature.js`）重构，**补齐旧 HTML 遗漏的俱乐部账期账户、额度占用/释放台账与还款提醒去重表**。

## 1. 核心设计要点

- **新旧账期单**　新单在签署快照中写入 `settlement_basis=RECEIVABLE_ONLY`，只按本单应收结算。保留历史 `credit_account`、`credit_reservation` 和 `credit_movement`，供旧单按原始凭据核对及释放。缺少预占不能推定为新单。
- **合同模板版本与订单冻结**：`contract_template_version` 管理正文与电子章 PNG 的草稿/生效/退役版本；签后建单时生成 `contract_order_agreement` 冻结正文、金额、`signature_image` 和 `signed_pdf` 文件引用，一单一份有效生效合同。
- **动态参数**　`credit_risk_policy` 的 `ORDER-WARNING` 配置管理基础现金折扣开关及折数、到期前提醒天数。基础折扣默认停用，启用才参与现金报价。旧列 `default_club_limit` 仅保留历史归档，不参与业务计算。提醒可选 0 至 30 个整数天，按当前配置和原到期日计算。提醒记录按 `(order_no, remind_node)` 去重，真实送达需通道联调。
- **编号和期限**　新增信用档位和模板分别使用 `ZQ`、`MB` 加同一档位主键。内置及历史档位保留原号。只有已启用且对应合同生效的非现金选项可用于下单。先签后建，`HT` 合同与 `DD` 订单数字部分一致。

## 2. 分域 ER 图（10 张表）

```mermaid
erDiagram
    credit_account ||--o{ credit_reservation : "订单额度占用"
    credit_account ||--o{ credit_movement : "额度变动流水"
    contract_template_profile ||--o{ contract_template_version : "template_code 模板版本"
    contract_template_version ||--o{ contract_order_agreement : "(template_code, template_version_no) 依据模板生成"

    credit_payment_term_option {
        bigint id PK
        varchar term_code UK
        varchar term_name
        int credit_days
        varchar contract_template_code "非现金档位对应模板编码"
        tinyint enabled
        bigint version
    }

    credit_risk_policy {
        bigint id PK
        varchar policy_version UK
        varchar default_term_code
        tinyint cash_discount_enabled "基础折扣开关，默认关闭"
        decimal cash_discount "基础现金折数，10 为原价"
        int warn_before_days "还款提醒提前天数，0 至 30"
        varchar risk_basis
        tinyint basis_confirmed
        int stage_one_days
        int stage_two_days
        int overdue_freeze_days
        decimal default_club_limit
        varchar status
        datetime effective_at
        bigint version
    }

    contract_template_profile {
        bigint id PK
        varchar template_code UK
        varchar title
        bigint version
        bigint created_by
        datetime created_at
        bigint updated_by
        datetime updated_at
        tinyint deleted
    }

    credit_account {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(64) club_code UK "俱乐部编码，逻辑关联 customer_club.club_code"
        decimal credit_limit "DECIMAL(18,2)，授信总额度"
        decimal used_amount "DECIMAL(18,2)，已占用金额"
        decimal frozen_amount "DECIMAL(18,2)，冻结金额"
        varchar(32) status "状态(ACTIVE/FROZEN/CLOSED)"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        bigint updated_by "BIGINT UNSIGNED，最后修改人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        datetime(6) updated_at "更新时间(UTC)"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    credit_reservation {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        bigint account_id "BIGINT UNSIGNED，兼容旧版账户键"
        varchar(64) club_code "授信账户俱乐部编码"
        varchar(32) order_no UK "销售订单号，逻辑关联 trade_order.order_no"
        decimal reserved_amount "DECIMAL(18,2)，当前占用金额"
        decimal released_amount "DECIMAL(18,2)，已释放金额"
        varchar(32) status "状态(RESERVED/PARTIAL_RELEASED/RELEASED)"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        bigint updated_by "BIGINT UNSIGNED，最后修改人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        datetime(6) updated_at "更新时间(UTC)"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    credit_movement {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        bigint account_id "BIGINT UNSIGNED，兼容旧版账户键"
        varchar(64) club_code "授信账户俱乐部编码"
        varchar(32) order_no "销售订单号，逻辑关联 trade_order.order_no，可空"
        varchar(32) biz_type "业务类型(RESERVE/RELEASE/REPAY/LIMIT_ADJUST/RETURN_RELEASE)"
        varchar(64) biz_no "防重业务单号"
        decimal delta_amount "DECIMAL(18,2)，额度占用变动额"
        decimal after_used_amount "DECIMAL(18,2)，变动后已用余额"
        datetime(6) occurred_at "发生时间(UTC)"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint updated_by "BIGINT UNSIGNED，更新人员工ID，未知或无员工时为空，可空"
        datetime(6) updated_at "更新时间（UTC），未知历史值为空，可空"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    credit_repayment_reminder {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(64) club_code "俱乐部编码，逻辑关联 customer_club.club_code"
        varchar(32) order_no "销售订单号，逻辑关联 trade_order.order_no"
        varchar(32) remind_node "提醒节点(BEFORE_3D/DUE_DAY/OVERDUE_1D等)"
        date due_date "到期日期"
        decimal unpaid_amount "DECIMAL(18,2)，当时未付金额"
        varchar(24) channel "发送渠道(MINI_INBOX/SMS)"
        varchar(24) status "状态(PENDING/SENT/FAILED)"
        datetime(6) sent_at "发送时间(UTC)，可空"
        datetime(6) created_at "创建时间(UTC)"
        datetime(6) updated_at "更新时间(UTC)"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，未知或无员工时为空，可空"
        bigint updated_by "BIGINT UNSIGNED，更新人员工ID，未知或无员工时为空，可空"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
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

    contract_signing_authority {
        bigint id PK "雪花ID"
        varchar club_code UK "俱乐部，与签署人联合唯一"
        varchar signer_user_no UK "签署会员"
        varchar buyer_name "采购主体全称"
        varchar buyer_code "采购主体登记编号"
        varchar seller_name "销售主体全称"
        varchar seller_code "销售主体登记编号"
        varchar signer_name "签署人姓名"
        varchar authorization_no "授权依据编号"
        varchar status "待核验、已核验、已撤销"
        datetime verified_at "核验时间"
        datetime expires_at "失效时间"
    }
    contract_order_agreement {
        json signed_snapshot "已签正文、主体、原件摘要与回执，历史可空"
        json signed_seal_image "签署时冻结的电子章引用"
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(32) contract_no UK "合同编号"
        varchar(32) order_no UK "销售订单号，逻辑关联 trade_order.order_no"
        varchar(64) club_code "俱乐部编码，逻辑关联 customer_club.club_code"
        varchar(64) template_code "合同模板编码，逻辑关联 contract_template_version.template_code"
        int template_version_no "签约模板版本，与模板编码共同定位版本，逻辑关联 contract_template_version.version_no"
        varchar(80) signer_name "签署人姓名，可空"
        varchar(32) signer_user_no "签署用户编号，逻辑关联 identity_user.user_no，可空"
        varchar(24) sign_mode "签署方式(HANDWRITING手写签/ESIGN三方电签)"
        json signature_image "手写签名图片引用，file_key 为私桶对象键，url 固定为空串，读取时按权限签发，可空"
        json signed_pdf "已签署合同 PDF 引用，file_key 为私桶对象键，url 固定为空串，读取时按权限签发，可空"
        decimal contract_amount "DECIMAL(18,2)，合同冻结金额"
        int credit_days "合同账期天数"
        date due_date "北京时间下单日期加成交账期自然日，历史记录可空"
        varchar(32) status "状态(PENDING_SIGN/SIGNED/VOID)"
        datetime(6) signed_at "签署生效时间(UTC)，可空"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        bigint updated_by "BIGINT UNSIGNED，最后修改人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        datetime(6) updated_at "更新时间(UTC)"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }
```

## 3. 关键索引与删除策略（全为策略 A：金融合同严禁删除）

- `credit_account` 通过 `club_code` 唯一定位俱乐部授信账户，扣减和释放额度使用 `version` 防并发冲突。
- `credit_movement` 只追加，`uk_credit_move_idem (biz_type, biz_no)` 幂等防重。`RESERVE` 使用 DD，`REPAY` 使用 AR，`RETURN_RELEASE` 使用 SH 并关联原 DD，调减额为负、剩余占用不得为负，收款只释放剩余占额。
- `credit_repayment_reminder` 按 `order_no` 和 `remind_node` 唯一去重。
- [签署迁移](../../mall-application/src/main/resources/db/migration/V202612172031__contract_signed_snapshot.sql)不创建授权或变更历史合同。已核实的签约资料按俱乐部和本人会员编号查询，签后原件不依赖资料或模板的最新版本。
- `contract_order_agreement` 通过 `order_no` 关联订单，按 `template_code` 与 `template_version_no` 定位签署时的合同模板版本。合同与账期均从下单日开始，旧订单保留原版本和期限。

## 业务编号与索引

以下表按 [V202612152000](../../mall-application/src/main/resources/db/migration/V202612152000__use_business_keys_only.sql) 的迁移结果列示。仅对下列各表，图中标注“可空”的字段允许 NULL，其余字段不允许 NULL。箭头表示逻辑关联，括号中的多个字段共同定位同一条记录。

| 表名 | 业务编号关联 | 主键以外的索引 |
|---|---|---|
| `credit_account` | `club_code` → `customer_club.club_code` | 唯一 `uk_credit_account_club_code (club_code)`<br>`idx_credit_acc_status (status)` |
| `credit_reservation` | `club_code` → `credit_account.club_code`（`idx_credit_reservation_club_code`）<br>`order_no` → `trade_order.order_no` | 唯一 `uk_credit_reservation_order_no (order_no)`<br>`idx_credit_res_acc (account_id, status)` |
| `credit_movement` | `club_code` → `credit_account.club_code`（`idx_credit_movement_club_code`）<br>`order_no` → `trade_order.order_no` | 唯一 `uk_credit_move_idem (biz_type, biz_no)`<br>`idx_credit_move_acc (account_id, occurred_at, id)`<br>`idx_credit_movement_order_no (order_no)` |
| `credit_repayment_reminder` | `club_code` → `customer_club.club_code`<br>`order_no` → `trade_order.order_no` | 唯一 `uk_credit_remind_dedup (order_no, remind_node)`<br>`idx_credit_remind_club (club_code, due_date)`<br>`idx_credit_repayment_reminder_club_code (club_code)`<br>`idx_credit_repayment_reminder_order_no (order_no)` |
| `contract_order_agreement` | `order_no` → `trade_order.order_no`<br>`club_code` → `customer_club.club_code`<br>`(template_code, template_version_no)` → `contract_template_version.(template_code, version_no)`<br>`signer_user_no` → `identity_user.user_no` | 唯一 `uk_contract_order_agreement_contract_no (contract_no)`<br>唯一 `uk_contract_order_agreement_order_no (order_no)`<br>`idx_contract_club (club_code, status, id)`<br>`idx_contract_order_agreement_club_code (club_code)`<br>`idx_contract_order_agreement_signer_user_no (signer_user_no)`<br>`idx_contract_order_agreement_template_code (template_code, template_version_no)` |

## 授信关联兼容升级

V202612221011 对预占、额度流水补入原授信账户唯一的 club_code。迁移前拒绝无来源账户、空俱乐部编码和与原订单归属冲突的记录。迁移保留历史版本、更新时间、金额和业务流水号。

- 结算报价从加锁账户读取俱乐部编码，下单预占和流水同事务写入。合同放行时核对原订单、俱乐部及占额。
- 还款按账款归属的俱乐部编码批量加锁，同一俱乐部按订单逐笔计算剩余占额，整批校验通过才更新。退货释放与重复事件核对原账户、俱乐部、订单、售后单和金额。归属冲突不得释放。
- 滚动升级保留原 account_id 给旧版和锁定行身份校验，既有旧写入不切换查询键。回滚应用无需反向改表。待旧实例退出，按原账户核对两表未补号与冲突数，补齐后才能另行收紧约束、退役兼容列。任何未识别归属都不得自动改挂到其他账户。
