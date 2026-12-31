# 07 · 交易订单与商品售后域（`mall-trade` + `mall-aftersale`）

基于 1207 双端原型（`order-detail.js`、`sales-privilege.js`、`warehouse-aftersales.js`、`aftersales-completion.js`、`order-aftersale.js`）重构。

## 1. 核心设计要点

- **报价与改价**　`trade_order_price_version` 冻结系统报价、销售改价或恢复首版时的折扣与应付。现金报价只在已启用的基础现金折扣与适用的俱乐部等级折扣中择优，账期不参与。有支付尝试或其他下游事实不得直接改价。销售档位按当前规则授权，调整配置不重算订单或应收。仅在授权销售确认并通过校验后更新成交版本和应收。支付和退货分摊核对成交版本。
- **订单和合同关联**　订单使用 `DD + 本单正数主键`。账期先签再建，`HT` 合同号与订单号共用数字部分，留存成交期限及应收。新单不占额，旧单保留原有占额凭据。重复提交复用首次结果。退货按实购行和成交版本核对[退货分摊与退款](09-finance.md)。
- **独立快照防篡改**：收货地址（`trade_order_address_snapshot`）、商品明细价格与箱规（`trade_order_item`）、赠品（`trade_order_gift`）均在下单时冻结快照，不随主档后续变更漂移。
- **补齐提醒发货记录**：`trade_order` 记录 `last_reminded_at`（或独立节流），支持小程序「提醒发货」功能。
- **售后与履约解耦**：客户自主申请与销售后台代办统一进入 `aftersale_request`，剩余可退换量 = 有效签收量 - 办理中占用 - 已结案处理量。

## 2. 分域 ER 图（15 张表）

```mermaid
erDiagram
    trade_order_price_version |o--o| trade_order : "(order_no, current_price_version_no) 当前报价"
    trade_order ||--o{ aftersale_request : "order_no 订单售后"
    trade_order ||--o{ trade_order_item : "order_no 订单商品快照"
    trade_order ||--o| trade_order_address_snapshot : "order_no 收货地址快照"
    trade_order ||--o{ trade_order_price_version : "order_no 报价与销售改价版本"
    trade_order ||--o{ trade_order_gift : "order_no 赠品明细"
    trade_order ||--o{ trade_order_status_log : "order_no 状态流转日志"
    trade_order |o--o{ trade_club_order_verification : "order_no 负责人短信验码"
    trade_order ||--o{ trade_delivery_acceptance : "order_no 客户签收批次"
    trade_delivery_acceptance ||--o{ trade_delivery_acceptance_item : "逐行实签明细"
    aftersale_request ||--o{ aftersale_request_item : "aftersale_no 售后商品明细"
    aftersale_request ||--o{ aftersale_event : "aftersale_no 审核/质检/处理事件"
    aftersale_event ||--o{ aftersale_event_item : "事件实收商品行"
    aftersale_request ||--o{ aftersale_evidence : "aftersale_no 售后照片凭证"

    trade_cart_item {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(32) user_no "用户编号，逻辑关联 identity_user.user_no"
        varchar(64) club_code "采购俱乐部编码，个人采购用空串，逻辑关联 customer_club.club_code"
        varchar(40) sale_product_no "在售商品编号，逻辑关联 catalog_listing.sale_product_no"
        varchar(64) sku_code "规格编码，逻辑关联 catalog_sku.sku_code"
        int quantity "购买件数"
        tinyint(1) selected "是否勾选结算"
        datetime(6) created_at "创建时间(UTC)"
        datetime(6) updated_at "更新时间(UTC)"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，未知或无员工时为空，可空"
        bigint updated_by "BIGINT UNSIGNED，更新人员工ID，未知或无员工时为空，可空"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    trade_order {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(32) order_no UK "订单号"
        varchar(24) order_type "主体类型(PERSONAL个人/CLUB俱乐部)"
        varchar(24) pay_mode "支付方式(CASH现金/CREDIT账期)"
        varchar(32) user_no "下单用户编号，逻辑关联 identity_user.user_no"
        varchar(64) club_code "采购俱乐部编码，个人订单为空，逻辑关联 customer_club.club_code，可空"
        bigint sales_owner_id "BIGINT UNSIGNED，归属销售员工ID，可空"
        varchar(32) policy_version "成交交易策略版本，逻辑关联 trade_policy_version.policy_version，可空"
        int current_price_version_no "当前报价序号，与订单号共同定位报价，逻辑关联 trade_order_price_version.version_no，可空"
        decimal goods_amount "DECIMAL(18,2)，商品原价总额"
        decimal discount_amount "DECIMAL(18,2)，优惠折扣总额"
        decimal payable_amount "DECIMAL(18,2)，当前应付总额"
        varchar(32) status "状态(PENDING_PAY/PENDING_SIGN/TO_SHIP/PARTIAL_SHIPPED/SHIPPED/COMPLETED/CANCELLED/CLOSED)"
        varchar(500) buyer_remark "买家下单备注，可空"
        varchar(255) cancel_reason "取消/关闭原因，可空"
        datetime(6) pay_expire_at "现金单支付截止时间(UTC)，可空"
        datetime(6) paid_at "支付放行时间(UTC)，可空"
        datetime(6) completed_at "整单完成时间(UTC)，可空"
        datetime(6) cancelled_at "取消/关闭时间(UTC)，可空"
        datetime(6) last_reminded_at "最近提醒发货时间(UTC)，可空"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        bigint updated_by "BIGINT UNSIGNED，最后修改人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        datetime(6) updated_at "更新时间(UTC)"
        varchar(24) buyer_phone_snapshot "下单时已核验的买家手机号快照，可空"
        decimal freight_amount "DECIMAL(18,2)，成交运费金额（人民币元），可空"
        varchar(64) credit_term_code "建单时冻结的账期档位编码，现金单为空，可空"
        int credit_term_days "建单时冻结的账期天数，现金单为空，可空"
        varchar(24) refund_status "原路退款 PENDING、FAILED、PARTIAL 或 REFUNDED，未记录时为空"
        decimal refunding_amount "DECIMAL(18,2)，原路退款在途金额，元，可空"
        decimal refunded_amount "DECIMAL(18,2)，累计成功退款，不含应收冲减，元，可空"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    trade_order_item {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(32) order_no "销售订单号，逻辑关联 trade_order.order_no"
        varchar(160) spu_name_snapshot "下单时商品名称快照"
        varchar(255) sku_spec_snapshot "下单时规格快照"
        varchar(64) base_unit_snapshot "成交时基础计量单位，可空"
        varchar(160) category_name_snapshot "成交时品类名称，可空"
        varchar(255) supplier_name_snapshot "成交时供应商名称，可空"
        int pieces_per_box "下单时箱规换算件数"
        int ordered_qty "订购件数"
        int shipped_qty "累计实发件数"
        int accepted_qty "累计有效签收件数"
        decimal unit_price "DECIMAL(18,2)，成交单价快照"
        decimal line_payable_amount "DECIMAL(18,2)，行应付小计"
        datetime(6) created_at "创建时间(UTC)"
        datetime(6) updated_at "更新时间(UTC)"
        varchar(40) sale_product_no "成交时的在售商品业务编号，逻辑关联 catalog_listing.sale_product_no"
        varchar(64) product_code "成交时的商品业务编码，逻辑关联 catalog_spu.code"
        varchar(64) sku_code "成交时的SKU业务编码，逻辑关联 catalog_sku.sku_code"
        varchar(24) sale_unit "成交的售卖单位（SINGLE单个或CASE整箱），可空"
        int sale_quantity "成交的售卖单位数，实购基础件数仍用ordered_qty，可空"
        decimal sale_unit_price "DECIMAL(18,2)，成交的每售卖单位单价（人民币元），可空"
        decimal line_discount_amount "DECIMAL(18,2)，成交行分摊的优惠（人民币元），可空"
        varchar(128) catalog_version "下单复核时读取的在售目录版本，可空"
        json cover_file_snapshot "成交时商品封面引用快照，file_key 为公桶对象键，url 为成交时公开访问地址，历史地址未知时为空串，可空"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，未知或无员工时为空，可空"
        bigint updated_by "BIGINT UNSIGNED，更新人员工ID，未知或无员工时为空，可空"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    trade_order_address_snapshot {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(32) order_no UK "销售订单号，逻辑关联 trade_order.order_no"
        bigint source_address_id "BIGINT UNSIGNED，来源地址簿ID，可空"
        varchar(80) receiver_name "收货人"
        varchar(24) receiver_phone "收货手机号"
        varchar(12) province_code "省级区划码"
        varchar(12) city_code "市级区划码"
        varchar(12) district_code "区县区划码"
        varchar(255) detail_address "详细地址"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint updated_by "BIGINT UNSIGNED，更新人员工ID，未知或无员工时为空，可空"
        datetime(6) updated_at "更新时间（UTC），未知历史值为空，可空"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    trade_order_price_version {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(32) order_no "销售订单号，逻辑关联 trade_order.order_no"
        int version_no "版本号(1起递增)"
        varchar(32) source_type "来源(SYSTEM_QUOTE/SALES_ADJUST/SALES_RESTORE)"
        decimal original_amount "DECIMAL(18,2)，商品折前总额（不含运费）"
        decimal discount_rate "DECIMAL(10,4)，适用折扣率，可空"
        decimal adjusted_amount "DECIMAL(18,2)，本版应付金额"
        varchar(255) reason "调价说明，可空"
        bigint operator_id "BIGINT UNSIGNED，调价操作人员工ID，可空"
        tinyint(1) is_active "是否当前有效版本"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        varchar(64) sales_rule_code "调价规则编码，逻辑关联 catalog_cash_discount_rule.rule_code，可空"
        varchar(120) sales_rule_name "改价时所用规则名称快照，可空"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint updated_by "BIGINT UNSIGNED，更新人员工ID，未知或无员工时为空，可空"
        datetime(6) updated_at "更新时间（UTC），未知历史值为空，可空"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    trade_order_gift {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(32) order_no "销售订单号，逻辑关联 trade_order.order_no"
        varchar(160) gift_name_snapshot "赠品名称快照"
        varchar(64) product_code "成交赠品商品编码，可空"
        varchar(255) sku_spec_snapshot "成交赠品规格摘要，可空"
        varchar(64) base_unit_snapshot "成交时基础计量单位，可空"
        varchar(160) category_name_snapshot "成交时品类名称，可空"
        varchar(255) supplier_name_snapshot "成交时供应商名称，可空"
        varchar(24) sale_unit "赠送单位 SINGLE 单个或 CASE 整箱"
        int sale_quantity "按赠送单位计量的数量"
        int pieces_per_box "每赠送单位的基础件数，单个为 1"
        int planned_qty "应赠件数"
        int delivered_qty "已发件数"
        datetime(6) created_at "创建时间(UTC)"
        datetime(6) updated_at "更新时间(UTC)"
        varchar(64) rule_no "成交时的买赠规则业务编号，逻辑关联 catalog_promo_gift_rule.rule_no"
        varchar(64) sku_code "成交时的赠品SKU业务编码，逻辑关联 catalog_sku.sku_code"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，未知或无员工时为空，可空"
        bigint updated_by "BIGINT UNSIGNED，更新人员工ID，未知或无员工时为空，可空"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    trade_order_status_log {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(32) order_no "销售订单号，逻辑关联 trade_order.order_no"
        varchar(32) from_status "变更前状态，可空"
        varchar(32) to_status "变更后状态"
        varchar(16) operator_type "操作方(CUSTOMER/STAFF/SYSTEM)"
        bigint operator_id "BIGINT UNSIGNED，操作人ID，可空"
        varchar(255) remark "流转说明，可空"
        datetime(6) occurred_at "发生时间(UTC)"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，未知或无员工时为空，可空"
        datetime(6) created_at "创建时间（UTC），未知历史值为空，可空"
        bigint updated_by "BIGINT UNSIGNED，更新人员工ID，未知或无员工时为空，可空"
        datetime(6) updated_at "更新时间（UTC），未知历史值为空，可空"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    trade_club_order_verification {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(32) order_no "销售订单号，逻辑关联 trade_order.order_no，可空"
        varchar(64) club_code "俱乐部编码，逻辑关联 customer_club.club_code"
        varchar(24) target_phone "接收验证码的负责人手机号"
        varchar(64) challenge_no UK "挑战唯一编号"
        varchar(128) code_hash "验证码摘要(严禁明文落库)"
        varchar(24) status "状态(PENDING/VERIFIED/EXPIRED)"
        datetime(6) verified_at "核验通过时间(UTC)，可空"
        datetime(6) expires_at "过期时间(UTC)"
        datetime(6) created_at "创建时间(UTC)"
        datetime(6) updated_at "更新时间(UTC)"
        varchar(32) buyer_no "下单用户编号，逻辑关联 identity_user.user_no，可空"
        char(64) checkout_token_hash "授权绑定的预结算令牌SHA-256摘要，可空"
        char(64) approval_token_hash UK "单次使用的负责人审批令牌SHA-256摘要，可空"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，未知或无员工时为空，可空"
        bigint updated_by "BIGINT UNSIGNED，更新人员工ID，未知或无员工时为空，可空"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    trade_delivery_acceptance {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(32) order_no "销售订单号，逻辑关联 trade_order.order_no"
        varchar(32) shipment_no UK "发货单号，逻辑关联 supply_shipment.shipment_no"
        varchar(64) acceptance_no UK "签收回执唯一业务编号，历史未采集时为空"
        varchar(24) accept_mode "客户 BUYER_CONFIRM、员工 STAFF_PROOF、物流 LOGISTICS，历史 AUTO_TIMEOUT"
        bigint confirmer_id "BIGINT UNSIGNED，确认人ID，可空"
        json proof_keys_json "签收私桶凭证数组，保存 file_key 和空 url，可空"
        datetime(6) accepted_at "有效签收时间(UTC)"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint updated_by "BIGINT UNSIGNED，更新人员工ID，未知或无员工时为空，可空"
        datetime(6) updated_at "更新时间（UTC），未知历史值为空，可空"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    trade_delivery_acceptance_item {
        bigint id PK
        bigint acceptance_id FK "兼容旧版签收记录"
        varchar(64) acceptance_no "签收回执编号"
        varchar(8) item_kind "来源类型 SALE 实购或 GIFT 赠品"
        bigint order_item_id "对应实购或赠品成交行 ID"
        int accepted_qty "本批实签件数"
        int rejected_qty "本批拒收件数"
        int short_qty "本批短少件数"
        bigint version "乐观锁版本"
        bigint created_by "创建人"
        datetime(6) created_at "创建时间"
        bigint updated_by "更新人"
        datetime(6) updated_at "更新时间"
        tinyint(1) deleted "逻辑删除标记"
    }

    aftersale_request {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(32) aftersale_no UK "售后单号"
        varchar(32) order_no "销售订单号，逻辑关联 trade_order.order_no"
        varchar(32) user_no "用户编号，逻辑关联 identity_user.user_no"
        varchar(64) club_code "俱乐部编码，逻辑关联 customer_club.club_code，可空"
        varchar(24) aftersale_type "类型(RETURN_REFUND退货退款/EXCHANGE换货)"
        varchar(24) source_channel "发起渠道(MINI买家/ADMIN后台代办)"
        varchar(32) status "状态(PENDING_REVIEW/APPROVED/RETURNING/INSPECTING/COMPLETED/REJECTED/CANCELLED)"
        varchar(32) reason_code "售后原因字典编码"
        varchar(500) reason_detail "原因补充说明，可空"
        decimal refund_amount "DECIMAL(18,2)，预计/核定退款金额"
        varchar(64) return_tracking_no "买家退回运单号，可空"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        bigint updated_by "BIGINT UNSIGNED，最后修改人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        datetime(6) updated_at "更新时间(UTC)"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    aftersale_request_item {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(32) aftersale_no "售后单号，逻辑关联 aftersale_request.aftersale_no"
        bigint order_item_id "BIGINT UNSIGNED，订单商品行ID"
        varchar(32) shipment_no "发货单号，逻辑关联 supply_shipment.shipment_no，可空"
        varchar(64) sku_code "规格编码，逻辑关联 catalog_sku.sku_code"
        int applied_qty "申请退换件数"
        int approved_qty "审核同意件数"
        int warehouse_received_qty "仓库质检实收件数"
        datetime(6) created_at "创建时间(UTC)"
        datetime(6) updated_at "更新时间(UTC)"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，未知或无员工时为空，可空"
        bigint updated_by "BIGINT UNSIGNED，更新人员工ID，未知或无员工时为空，可空"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    aftersale_event {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(32) aftersale_no "售后单号，逻辑关联 aftersale_request.aftersale_no"
        varchar(32) event_type "事件类型(REVIEW/RETURN_SHIP/WAREHOUSE_CHECK/EXCHANGE_SHIP/CLOSE)"
        bigint operator_id "BIGINT UNSIGNED，操作人ID，可空"
        varchar(500) remark "处理意见，可空"
        datetime(6) occurred_at "发生时间(UTC)"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，未知或无员工时为空，可空"
        datetime(6) created_at "创建时间（UTC），未知历史值为空，可空"
        bigint updated_by "BIGINT UNSIGNED，更新人员工ID，未知或无员工时为空，可空"
        datetime(6) updated_at "更新时间（UTC），未知历史值为空，可空"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    aftersale_event_item {
        bigint id PK
        bigint event_id FK
        bigint request_item_id FK
        int processed_qty
        varchar quality_result
    }

    aftersale_evidence {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(32) aftersale_no "售后单号，逻辑关联 aftersale_request.aftersale_no"
        varchar(24) stage "阶段(APPLY买家申请/WAREHOUSE_CHECK仓库收货/EXCHANGE_SHIP换货发货)"
        json file_ref "售后举证文件引用，file_key 为私桶对象键，url 固定为空串，读取时按权限签发"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint updated_by "BIGINT UNSIGNED，更新人员工ID，未知或无员工时为空，可空"
        datetime(6) updated_at "更新时间（UTC），未知历史值为空，可空"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }
```

## 3. 关键索引与删除策略

- `trade_cart_item` 按 `user_no`、`club_code` 和 `sku_code` 判重。个人采购的 `club_code` 为非空字符串字段，默认值是空串。
- `trade_order` 的 `chk_trade_order_number` 约束要求 `id > 0`，且 `order_no` 按字节等于大写 `DD` 拼接该行主键的十进制表示。适用于所有写入途径及逻辑删除行。
- `trade_order` 按 `user_no` 关联下单会员，按 `club_code` 关联采购俱乐部，个人订单的俱乐部编码为空。`policy_version` 冻结交易策略版本。`order_no` 与 `current_price_version_no` 共同定位当前报价版本。
- `aftersale_request` 通过 `order_no` 追溯销售订单。申请明细、附件和事件均以 `aftersale_no` 关联申请。
- [V202612152060](../../mall-application/src/main/resources/db/migration/V202612152060__trade_price_comment_and_cart_index.sql) 先核对购物车普通索引和唯一索引的列、次序、类型与可见性，再移除重复的普通索引。报价 `original_amount` 保存商品折前总额，不含运费。还原调价前应付金额时按订单号取上一版 `adjusted_amount`。

## 4. 订单展示字典

[V202612152050](../../mall-application/src/main/resources/db/migration/V202612152050__order_status_dictionaries.sql) 在同一事务新增四组字典，主键或唯一键冲突时停止，避免覆盖已有设置。字典只提供展示顺序和文案。履约进度、支付结果和商品状态由业务代码根据单据事实分别判定，订单不重复保存展示文字。

| 字典编码 | 选项（按显示顺序） |
|---|---|
| `trade_order_status` | `PENDING_OUTBOUND` 待出库、`PARTIAL_OUTBOUND` 部分出库、`PENDING_SIGN` 待签收、`COMPLETED` 已完成 |
| `trade_order_pay_mode` | `CASH` 现金支付、`CREDIT` 账期支付 |
| `trade_order_payment_status` | `UNPAID` 待支付、`PAID` 已支付、`CANCELED` 已取消 |
| `trade_order_item_status` | `PENDING_OUTBOUND` 待出库、`PENDING_SIGN` 待签收、`SIGNED` 已签收、`PENDING_AFTER_SALE` 待售后、`AFTER_SALE_COMPLETED` 已售后 |

管理端通过 `GET /api/admin/v1/system/dicts?codes=trade_order_status,trade_order_pay_mode,trade_order_payment_status,trade_order_item_status` 一次读取。订单字典要求 `orders` 全局权限，混合请求同样校验。类型与条目均须启用且未删除，按 `dict_code` 和类型 ID 同时匹配。每组按 `sort_order`、`id` 升序排列，缺失或停用的类型返回空数组。导出使用同一查询生成编码到名称的映射。

## 业务编号与索引

以下表按 [V202612152000](../../mall-application/src/main/resources/db/migration/V202612152000__use_business_keys_only.sql) 的迁移结果列示，购物车索引和报价注释同步至 `V202612152060`。仅对下列各表，图中标注“可空”的字段允许 NULL，其余字段不允许 NULL。箭头表示逻辑关联，括号中的多个字段共同定位同一条记录。

| 表名 | 业务编号关联 | 主键以外的索引 |
|---|---|---|
| `trade_cart_item` | `user_no` → `identity_user.user_no`<br>`club_code` → `customer_club.club_code`<br>`sale_product_no` → `catalog_listing.sale_product_no`<br>`sku_code` → `catalog_sku.sku_code` | 唯一 `uk_cart_user_club_sku (user_no, club_code, sku_code)`<br>`idx_trade_cart_item_club_code (club_code)`<br>`idx_trade_cart_item_sale_product_no (sale_product_no)`<br>`idx_trade_cart_item_sku_code (sku_code)` |
| `trade_order` | `user_no` → `identity_user.user_no`<br>`club_code` → `customer_club.club_code`<br>`policy_version` → `trade_policy_version.policy_version`<br>`(order_no, current_price_version_no)` → `trade_order_price_version.(order_no, version_no)`<br>`credit_term_code` → `credit_payment_term_option.term_code` | 唯一 `uk_trade_order_order_no (order_no)`<br>`idx_order_club (club_code, status, id)`<br>`idx_order_expire (status, pay_expire_at)`<br>`idx_order_sales (sales_owner_id, status, id)`<br>`idx_order_user (user_no, status, id)`<br>`idx_trade_order_club_code (club_code, created_at)`<br>`idx_trade_order_created_id (created_at DESC, id DESC)`<br>`idx_trade_order_policy_version (policy_version)`<br>`idx_trade_order_user_no (user_no, created_at)` |
| `trade_order_item` | `order_no` → `trade_order.order_no`<br>`sale_product_no` → `catalog_listing.sale_product_no`<br>`product_code` → `catalog_spu.code`<br>`sku_code` → `catalog_sku.sku_code` | `idx_trade_order_item_order_no (order_no)`<br>`idx_trade_order_item_sku_order (sku_code, order_no)`<br>`idx_order_item_listing_no (sale_product_no)` |
| `trade_order_address_snapshot` | `order_no` → `trade_order.order_no` | 唯一 `uk_trade_order_address_snapshot_order_no (order_no)` |
| `trade_order_price_version` | `order_no` → `trade_order.order_no`<br>`sales_rule_code` → `catalog_cash_discount_rule.rule_code` | 唯一 `uk_trade_order_price_version_order_no (order_no, version_no)`<br>`idx_trade_order_price_version_sales_rule_code (sales_rule_code)` |
| `trade_order_gift` | `order_no` → `trade_order.order_no`<br>`rule_no` → `catalog_promo_gift_rule.rule_no`<br>`sku_code` → `catalog_sku.sku_code` | `idx_trade_order_gift_order_no (order_no)`<br>`idx_order_gift_rule_no (rule_no)` |
| `trade_order_status_log` | `order_no` → `trade_order.order_no` | `idx_order_log_order (order_no, id)`<br>`idx_trade_order_status_log_order_no (order_no)` |
| `trade_club_order_verification` | `order_no` → `trade_order.order_no`<br>`club_code` → `customer_club.club_code`<br>`buyer_no` → `identity_user.user_no` | 唯一 `uk_trade_club_order_verification_challenge_no (challenge_no)`<br>唯一 `uk_trade_club_verification_approval_token_hash (approval_token_hash)`<br>`idx_club_verify_club (club_code, status)`<br>`idx_trade_club_order_verification_buyer_no (buyer_no)`<br>`idx_trade_club_order_verification_club_code (club_code)`<br>`idx_trade_club_order_verification_order_no (order_no)` |
| `trade_delivery_acceptance` | `order_no` → `trade_order.order_no`<br>`shipment_no` → `supply_shipment.shipment_no` | 唯一 `uk_trade_delivery_acceptance_shipment_no (shipment_no)`<br>`idx_trade_delivery_acceptance_order_no (order_no)`<br>唯一 `uk_trade_acceptance_no (acceptance_no)` |
| `trade_delivery_acceptance_item` | `acceptance_no` → 签收回执编号（`idx_acceptance_item_no`），`acceptance_id` 兼容旧版，`item_kind + order_item_id` → 成交行 | `idx_acceptance_source (item_kind, order_item_id, acceptance_id)` |
| `aftersale_request` | `order_no` → `trade_order.order_no`<br>`user_no` → `identity_user.user_no`<br>`club_code` → `customer_club.club_code` | 唯一 `uk_aftersale_request_aftersale_no (aftersale_no)`<br>`idx_aftersale_order (order_no, status, id)`<br>`idx_aftersale_request_club_code (club_code)`<br>`idx_aftersale_request_order_no (order_no)`<br>`idx_aftersale_request_user_no (user_no)`<br>`idx_aftersale_status (status, updated_at, id)`<br>`idx_aftersale_user (user_no, status, id)` |
| `aftersale_request_item` | `aftersale_no` → `aftersale_request.aftersale_no`<br>`shipment_no` → `supply_shipment.shipment_no`<br>`sku_code` → `catalog_sku.sku_code` | `idx_aftersale_request_item_aftersale_no (aftersale_no)`<br>`idx_aftersale_request_item_shipment_no (shipment_no)`<br>`idx_aftersale_request_item_sku_code (sku_code)` |
| `aftersale_event` | `aftersale_no` → `aftersale_request.aftersale_no` | `idx_afs_event_req (aftersale_no, id)`<br>`idx_aftersale_event_aftersale_no (aftersale_no)` |
| `aftersale_evidence` | `aftersale_no` → `aftersale_request.aftersale_no` | `idx_afs_evid_req (aftersale_no, stage)`<br>`idx_aftersale_evidence_aftersale_no (aftersale_no)` |

## 成交快照与退款进度

新单按建单时的实购、赠品来源行保存快照。赠送单位、数量与箱规须同时提供，单位数乘每单位件数等于应赠件数。历史缺失的快照不按现行主档回填。

退款以原支付业务号、订单号和退款号关联，渠道尝试另按退款号和轮次唯一。订单保存进度及在途、成功金额，三项同时为空表示未记录。原路退款与账期未收冲减分开记录。在途加成功金额不得高于成交应付。核准入账、渠道回执或确认失败后重试时，同一事务重算订单进度。详见[退货、撤销及回写](../business/账期与售后.md)及[财务表](09-finance.md)。

## 成交活动及超时轨迹

V202612211315 增加 trade_order_gift.promotion_snapshot。随赠品行冻结成交买赠条件，数量门槛使用当时的在售箱规，售后不能从当前活动倒推。历史空值保持未知。赠品回收不参与商品退款金额分配。付款期限使用原提交记录和订单截止时间交叉校验。超时处置、催发货与消息回执的业务键见[订单任务说明](../architecture/订单超时关单与会员账款.md)。
