# 全库 12 模块表目录与边界总览

本文档为 `rigour-mall-backend` 数据库重新设计的**全局骨架**，严格遵循 [数据库与库表设计规范](../development/database.md) 与 [多人与 AI 协同规范](../development/collaboration.md)。

> **三层联动产物（基于 1207 双端最新原型 + 架构 V5.0 重构，不沿用存在缺漏的 12月11日旧 HTML）**：
> 1. **分域设计文档**（`docs/database/01-*.md` ~ `10-*.md`）：全系统 10 份分域文档，含 Mermaid 分域 ER 图、逐字段字典、索引与删除策略；
> 2. **双视图 DBML 源码**：
>    - `docs/database/mall-schema-full.dbml`：**架构总控全系统版（110 张表）**，覆盖 12 业务模块 + 公共底座；
>    - `docs/database/mall-schema.dbml`：**核心 6 域精简版（41 张表）**，便于日常快速查看 IAM/用户/俱乐部/客服/供应商/品类商品/看板；
> 3. **正式 Flyway SQL**（`mall-application/src/main/resources/db/migration/`）：评审定稿后一键对齐落地，确保图、文档与数据库 100% 一致。

## 商城交易编号约束

在售、订单、财务统一由服务端生成新增业务编号。测试、导入、重试和线上写入遵守相同规则。大写前缀后直接拼接正数十进制，范围 1 至 9223372036854775807，不补零、不接受符号、空白或大小写变体。主键型编号必须与指定主键逐字节一致，不能仅匹配前缀。技术凭据和外部凭据另列。

| 单据 | 编号来源 |
| --- | --- |
| 订单、账期合同 | `DD + 订单主键`，`HT + 同一订单主键`。合同核对订单号后缀，不使用合同记录主键。 |
| 货架、普通买赠、默认满额赠 | `ZS + 货架主键`、`MZ + 规则主键`。小程序默认满额赠固定 `PR-DEFAULT-MINI_PROGRAM`。 |
| 现金单销售折扣授权、信用档位、模板 | `CD + 规则主键`、`ZQ + 档位主键`、`MB + 同一档位主键`。内置及存量档位与模板保留旧号。 |
| 应收、应付、收款、付款 | `AR`、`AP`、`SK`、`FK` 各加对应记录主键。应付引用的采购验收号沿用上游编号。 |
| 商城支付、退款 | 销售支付 `ZF + 支付流水主键`、销售退款 `TK + 退款流水主键`。不替代微信交易号或渠道退款号。 |
| 开票申请、销项和进项发票内部编号 | `KP`、`FP` 加服务端独立分配的正数流水，票面号码另行记录。 |
| 授信流水引用 | `RESERVE` 引用本单 DD，`REPAY` 引用应收 AR，`RETURN_RELEASE` 引用公共售后 SH。按业务类型与业务号防重。 |
| 负责人验证 | `challenge_no` 为服务端生成的 32 位小写十六进制串，绑定订单时校验 DD。 |
| 收款和供应商付款的外部凭据 | `bank_serial_no` 使用真实交易或银行流水，新增必填 1 至 128 字符，无空白和控制字符。无凭据不得使用内部编号代填。 |

### 迁移与检查

- `V202612181900` 和 `V202612181930` 校验订单、在售、促销、档位及模板、合同、账款、收付款和发票编号，并校验相关来源。对脚本明确兼容的历史值，用原主键及原编号组合的摘要限定例外，包括相关模板、规则类型和渠道或外部凭据。旧记录正常编辑保留原关联，不为新记录开放旧号。未设历史例外的数据应在变更前核对。迁移不删单、不重编号。
- `V202612181930` 增加 `trade_order_item.idx_order_item_listing_no(sale_product_no)` 与 `trade_order_gift.idx_order_gift_rule_no(rule_no)`，用于删除前检查订单引用。
- `V202612182010` 增加基础现金折扣开关、运营参数约束和退货释放额度的来源及金额校验。`V202612182015` 增加 `finance_return_line`，校验商城支付、退货退款单号。见[账期与合同](08-credit-contract.md)及[财务](09-finance.md)。
- `V202612191355` 限定现金单销售折扣授权的折前门槛、期限、倍率区间及历史留档。新建默认停用。有效销售授权只开放手动改价档位，不参与商品、购物车或订单报价。见[销售折扣授权](10-operations-home-hawk-infra.md#销售折扣授权)。
- 数据库检查本行约束，服务端在事务内复核授权、签约、来源归属、报价版本、授信余额和幂等。隔离验证入口包括 `OrderNumberConstraintTest`、`BusinessNumberConstraintTest`、`DynamicCheckoutPolicyWorkflowTest`、`MiniOrderRefundWorkflowTest` 和 `CreditReturnSettlementWorkflowTest`。以上版本为仓库内脚本，实际执行情况以目标库 Flyway 历史为准。

## 分域设计文档索引

| 文档 | 覆盖域与表数 |
|---|---|
| [01-iam.md](01-iam.md) | 后台系统、角色、动态菜单、权限与审计（10 张） |
| [02-identity-customer.md](02-identity-customer.md) | 商城用户（2 张）+ 俱乐部与收货地址（8 张） |
| [03-support.md](03-support.md) | 客户服务工单、消息/内部备注、FAQ 与设置（5 张，补齐旧稿缺失） |
| [04-supplier-catalog.md](04-supplier-catalog.md) | 供应商档案（5 张）+ 品类与商品主档（4 张） |
| [05-operations-dashboard.md](05-operations-dashboard.md) | 运营看板、实时数据中心读模型与浏览记录（3 张，补齐读模型） |
| [06-supply-fulfillment.md](06-supply-fulfillment.md) | 仓库、库存与通用流水台账、备货采购、批量调拨与履约出库（18 张，补齐流水账与调拨主单） |
| [07-trade-aftersale.md](07-trade-aftersale.md) | 购物车、订单、报价改价、签收（10 张）+ 商品售后（5 张） |
| [08-credit-contract.md](08-credit-contract.md) | 账期档位、风控、额度账户与流水、催款提醒、电子合同及签署授权 |
| [09-finance.md](09-finance.md) | 支付、退货分摊与退款、客户应收核销、供应商应付及进销项发票（19 张） |
| [10-operations-home-hawk-infra.md](10-operations-home-hawk-infra.md) | 在售货架与促销（8 张）+ 首页结构化表与待办（5 张）+ 鹰眼设备（4 张）+ 公共文件/Inbox/Outbox（3 张） |

---

## 1. 相比 12月11日旧评审稿的核心纠偏

| 纠偏项 | 旧评审稿 / 旧代码问题 | 新设计统一标准 |
|---|---|---|
| **主键类型** | `iam_*` / `support_faq` 用 `CHAR(36)`，业务新表用 `BIGINT`，混合割裂 | **全库一刀切统一 `BIGINT UNSIGNED`**（含重整后的 `iam_*`、`support_*`），对外 JSON 一律序列化为 `String` |
| **会话表** | MySQL 存 `SPRING_SESSION` 拖累交易主库 | **彻底移除 `SPRING_SESSION`**，管理端与小程序端统一走 Redis Bearer Token 与权限缓存 |
| **跨模块外键** | 147 条外键跨模块混建，破坏模块化单体边界 | **严禁跨模块建物理 FK**，跨模块一律改逻辑引用 + 索引 + `mall-application` 编排校验 |
| **客服域缺口** | 78 张表中 `support_*` 为 0 张，误写“FAQ 本期排除” | **补全 5 张客服表**（`support_faq` 重整 + `support_ticket` / `message` / `attachment` / `setting`），完整承接 1207 原型 02B |
| **看板读模型** | 仅写“按查询口径计算”，高并发直扫交易明细大表 | **新增 2 张聚合读模型表**（`operations_daily_sales_summary`、`operations_region_sales_summary`），与交易写入解耦 |
| **鹰眼域缺口** | `hawk_*` 为 0 张，缺少稳定外部映射载体 | **预留 4 张鹰眼表**（`hawk_club_mapping` 等，二期/最后接入） |
| **公共列与时间** | `DATETIME` 精度不统一、缺少统一审计列与 `version` | 统一 `DATETIME(6)` UTC + `version` + `created_by`/`updated_by`（`BIGINT UNSIGNED`） |

---

## 2. 12 个业务模块间逻辑关系总图

> 箭头表示**逻辑引用方向**（指向被引用主档），**不建立跨模块数据库物理外键**。

```mermaid
flowchart LR
    subgraph Platform["平台与权限底座"]
        IAM["mall-identity · iam_*<br/>员工/角色/菜单/数据范围/审计"]
    end

    subgraph CustomerDomain["用户、俱乐部与客服"]
        IDU["mall-identity · identity_*<br/>商城用户/微信绑定"]
        CUST["mall-customer · customer_*<br/>俱乐部/采购角色/等级/地址"]
        SUPP["mall-support · support_*<br/>工单/消息/FAQ/客服设置"]
    end

    subgraph GoodsDomain["供应商、商品与履约"]
        SUP_S["mall-supply · supply_supplier*<br/>供应商档案/供货行/联系人/银行/证照"]
        CAT["mall-catalog · catalog_*<br/>品类/SPU/SKU/货架/促销折扣"]
        SUP_W["mall-supply · supply_warehouse/stock/shipment*<br/>仓库/备货/采购验收/库存/调拨/发货"]
    end

    subgraph TradeFinanceDomain["交易、账期合同、财务与售后"]
        TRD["mall-trade · trade_*<br/>购物车/订单/报价快照/签收"]
        CRD["mall-credit · credit_*<br/>账期档位/风控策略"]
        CON["mall-contract · contract_*<br/>合同模板/订单电子合同"]
        FIN["mall-finance · finance_*<br/>支付/应收/收款核销/发票"]
        AFS["mall-aftersale · aftersale_*<br/>退换货申请/明细/质检事件"]
    end

    subgraph OpsHawkDomain["运营看板与鹰眼设备"]
        OPS["mall-operations · operations_*<br/>首页内容/浏览记录/看板读模型"]
        HAWK["mall-hawk · hawk_*<br/>设备映射/绑定/续约/报修"]
    end

    CUST --> IDU
    CAT --> SUP_S
    SUP_W --> IAM
    SUP_W --> SUP_S
    SUP_W --> CAT
    TRD --> IDU
    TRD --> CUST
    TRD --> CAT
    CON --> TRD
    CON --> CRD
    FIN --> TRD
    FIN --> AFS
    AFS --> TRD
    AFS --> SUP_W
    SUPP --> IDU
    SUPP --> TRD
    OPS --> CAT
    OPS --> TRD
    HAWK --> CUST
    HAWK --> FIN
```

---

## 3. 全库表目录与写入归属（共 99 张逻辑表）

**删除策略图例**：
- **A（禁删，仅停用/撤权）**：保留全量历史与审计追溯；
- **B（受控逻辑删除 `deleted`）**：仅允许误建且无业务引用时逻辑删；
- **C（物理删除）**：仅限个人草稿/购物车/地址簿等无历史依赖记录。

### 3.1 系统与权限域 · `mall-identity`（`iam_*`，10 张）—— 本期优先精修

| 表名 | 中文名 | 删除策略 | 说明 |
|---|---|---|---|
| `iam_account` | 后台员工账号 | A | 账号、密码摘要、`credential_version`、锁定计数 |
| `iam_unit` | 组织与仓库授权单元 | A | 部门与仓库数据范围单元，与 `supply_warehouse` 显式映射 |
| `iam_account_unit` | 员工归属组织/仓库关联 | C | 员工与授权单元多对多关联 |
| `iam_role` | 角色定义 | B | 6 类内置角色（禁删）+ 自定义角色（无员工分配时可删） |
| `iam_account_role` | 员工角色关联 | C | 员工与角色多对多关联 |
| `iam_permission` | 页面与按钮权限目录 | A | 声明 `code`、所属页面 `view_key`、可用数据范围 |
| `iam_role_grant` | 角色权限与数据范围授权 | C | `(role_id, permission_id, scope)` 组合授权 |
| `iam_menu` | 动态导航菜单 | B | 目录、页面路径、`view_key`、排序与启停 |
| `iam_audit` | 系统操作审计日志 | A | 只追加，记录经办人、动作、目标、来源 IP、前后快照 |
| `iam_audit_unit` | 审计日志所属组织快照 | A | 只追加，支撑按部门/仓库范围过滤操作日志 |

### 3.2 商城用户域 · `mall-identity`（`identity_*`，2 张）—— 本期优先精修

| 表名 | 中文名 | 删除策略 | 说明 |
|---|---|---|---|
| `identity_user` | 商城用户主档 | A | 昵称、头像 Key、核验手机号、账号状态（停用保留历史订单） |
| `identity_wechat_binding` | 微信登录绑定 | A | `app_id + open_id` 唯一绑定，`union_id` 跨端识别 |

### 3.3 俱乐部与收货地址域 · `mall-customer`（`customer_*`，8 张）—— 本期优先精修

| 表名 | 中文名 | 删除策略 | 说明 |
|---|---|---|---|
| `customer_user_address` | 个人收货地址簿 | C | 下单时写入订单独立快照，本人可删地址簿条目 |
| `customer_club` | 俱乐部档案 | A | 编码、名称、地区、主体抬头、归属销售、当前等级、状态 |
| `customer_club_purchase_role` | 俱乐部采购角色 | A | 负责人/店长手机号与用户绑定、生效/撤权留痕 |
| `customer_club_attachment` | 俱乐部档案附件 | B | 营业执照等受控文件 Key 引用 |
| `customer_club_address` | 俱乐部收货地址 | B | 俱乐部常用地址，被订单引用后保留来源标识 |
| `customer_club_level_rule` | 俱乐部等级规则版本 | A | 消费门槛与折扣权益配置版本，停用保留历史关联 |
| `customer_club_level_change` | 俱乐部等级变更记录 | A | 只追加，记录升降级依据与经办信息 |
| `customer_club_order_access_grant` | 俱乐部历史订单授权 | A | 人员变动后的历史查单/代办专项授权与撤权 |

### 3.4 客户服务域 · `mall-support`（`support_*`，5 张）—— 本期优先补全精修

| 表名 | 中文名 | 删除策略 | 说明 |
|---|---|---|---|
| `support_faq` | 常见问题知识库 | B | 重整为 `BIGINT`，区分普通 FAQ 与快捷 FAQ、分类、排序、启停 |
| `support_ticket` | 客服工单主表 | A | 客户/俱乐部提交、状态流转、分配客服、关联订单引用 |
| `support_ticket_message` | 客服工单消息与内部备注 | A | 只追加，`visibility` 严格区分 `PUBLIC`（客户可见）与 `INTERNAL`（仅客服可见） |
| `support_ticket_attachment` | 工单消息附件 | A | 图片等受控对象存储 Key 引用 |
| `support_setting` | 客服接待与服务配置 | A | 服务时间、联系电话、自动提示语、快捷 FAQ 上限等配置 |

### 3.5 供应商档案域 · `mall-supply`（`supply_supplier*`，5 张）—— 本期优先精修

> 共用 `mall-supply` 模块分工：本组 5 张表由供应商模块主责人写入；其余 19 张仓储履约表由供应链同事主责写入。

| 表名 | 中文名 | 删除策略 | 说明 |
|---|---|---|---|
| `supply_supplier` | 供应商主档 | B | 编码、名称、合作状态、独立启停；仅误建且无业务引用可逻辑删 |
| `supply_supplier_contact` | 供应商联系人 | B | 多联系人、默认联系人标记 |
| `supply_supplier_bank_account` | 供应商银行账户 | B | 对公收款账户、开户行、默认结算账户 |
| `supply_supplier_certificate` | 供应商资质证照 | B | 营业执照/授权书等文件 Key 与有效期 |
| `supply_supplier_offer` | 供应商可供商品行 | B | 关联 `catalog_spu`（逻辑引用）、供货价、起订量、有效期与启停 |

### 3.6 品类与商品域 · `mall-catalog`（`catalog_*`，12 张）—— 前 4 张本期优先精修

> 共用 `mall-catalog` 模块分工：前 4 张（品类与商品库主档）由主档负责人写入；后 8 张（在售货架与促销规则）由在售运营同事写入。

| 表名 | 中文名 | 删除策略 | 归属切分 |
|---|---|---|---|
| `catalog_category` | 商品品类 | B | **主档负责人**：支持层级/排序/启停、账期默认品类属性 |
| `catalog_spu` | 商品主档 SPU | B | **主档负责人**：编码、名称、品类、默认供应商逻辑引用、箱规、状态 |
| `catalog_product_attribute` | 商品规格/参数属性 | C | **主档负责人**：SPU 下的结构化参数与规格定义 |
| `catalog_sku` | 商品销售规格 SKU | A | **主档负责人**：SKU 编码、规格组合、基准价、箱规换算件数、状态 |
| `catalog_listing` | 小程序在售发布 | B | 在售负责人维护。每渠道、SKU 至多一条未删除记录。只有待发布、从未发布且没有订单引用的草稿可逻辑删除。 |
| `catalog_listing_image` | 在售商品效果图 | C | 在售负责人：多图顺序与受控文件 Key |
| `catalog_listing_request` | 在售写入幂等记录 | A | 在售负责人：按员工、动作与请求键去重和重放 |
| `catalog_cash_discount_rule` | 现金折扣规则 | B | 订单管理维护销售手动改价的收货地区、有效期、折前门槛及必填的折扣上下限。仅允许按业务条件逻辑删除已停用规则。 |
| `catalog_promo_gift_rule` | 买赠规则 | B | 在售负责人：普通买赠与每渠道唯一默认满额赠。只有从未生效且无历史引用的普通规则可逻辑删除 |
| `catalog_promo_gift_rule_item` | 买赠门槛与赠品规格 | B | 在售负责人：按规则编号和规格编码逻辑关联，保留角色、数量、单位与箱规快照 |
| `catalog_promo_gift_request` | 买赠写入幂等记录 | A | 在售负责人：按员工、动作与请求键保存请求摘要和响应 |
| `catalog_business_sequence` | 历史商品管理编号流水 | A | 保留原分配记录。新货架及普通买赠不再从该表领取号段。 |

### 3.7 运营看板与首页运营域 · `mall-operations`（`operations_*`，5 张）—— 前 3 张本期优先精修

> 共用 `mall-operations` 模块分工：前 3 张（看板读模型 + 浏览记录）由看板/用户负责人写入；后 2 张（小程序首页内容）由首页运营同事写入。

| 表名 | 中文名 | 删除策略 | 归属切分 |
|---|---|---|---|
| `operations_user_browse_event` | 商城用户浏览记录 | A | **看板/用户负责人**：只追加，支撑后台用户浏览历史与热度分析 |
| `operations_daily_sales_summary` | 商城日度经营汇总读模型 | A | **看板负责人**：按日/品类汇总下单额、实收额、订单量、售后额 |
| `operations_region_sales_summary` | 地区与俱乐部实时数据中心读模型 | A | **看板负责人**：按省市/仓库/俱乐部维度汇总，支撑 01B 地图与排行 |
| `operations_home_content_version` | 首页 Banner/公告/推荐版本 | A | 首页运营同事：排期与发布版本 |
| `operations_home_setting` | 首页栏目显示设置 | A | 首页运营同事：轮播间隔、热销模式与阈值 |

### 3.8 其他业务域总清单（供跨模块契约对齐，由对应同事细化）

| 模块 | 表数量 | 核心表清单 |
|---|---:|---|
| **`mall-supply`（仓储履约部分）** | 19 | `supply_warehouse`、`supply_warehouse_inventory`、`supply_fulfillment_policy`、`supply_stock_plan` / `_item` / `_review`、`supply_delivery_batch` / `_item`、`supply_receipt` / `_item`、`supply_stock_request` / `_item`、`supply_order_stock_event`、`supply_warehouse_transfer_receipt` / `_item`、`supply_shipment` / `_item`、`supply_order_delivery_exception`、`supply_order_gift_movement` |
| **`mall-trade`（交易订单）** | 13 | `trade_cart_item`、`trade_order`、`trade_order_item`、`trade_order_address_snapshot`、`trade_order_price_version`、`trade_order_gift`、`trade_order_status_log`、`trade_club_order_verification`、`trade_delivery_acceptance` / `_item`、`trade_policy_version`、`trade_order_submission`、`trade_order_admin_request` |
| **`mall-credit`（账期风控）** | 6 | `credit_payment_term_option`、`credit_risk_policy`、`credit_account`、`credit_reservation`、`credit_movement`、`credit_repayment_reminder` |
| **`mall-contract`（电子合同）** | 4 | `contract_template_profile`、`contract_template_version`、`contract_order_agreement`、`contract_signing_authority` |
| **`mall-finance`（资金发票）** | 19 | `finance_payment_txn`、`finance_receivable` / `_part`、`finance_receipt` / `_allocation` / `_attachment`、`finance_after_sale_adjustment`、`finance_invoice_request` / `_order` / `_event`、`finance_invoice_document` / `_order` / `_file_version`、`finance_refund_txn`、`finance_return_line`、`finance_supplier_payable`、`finance_supplier_payment`、`finance_supplier_payment_voucher`、`finance_supplier_invoice` |
| **`mall-aftersale`（商品售后）** | 5 | `aftersale_request` / `_item`、`aftersale_event` / `_item`、`aftersale_evidence` |
| **`mall-hawk`（鹰眼设备·预留）** | 4 | `hawk_club_mapping`、`hawk_device_binding`、`hawk_renewal_order`、`hawk_device_aftersale` |

---

## 4. 关键跨模块逻辑关联契约

| 关联场景 | 引用方表.列 | 目标方表.列 | 校验与同步规则 |
|---|---|---|---|
| 仓库权限对照 | `supply_warehouse.iam_unit_id` | `iam_unit.id` | 仓库创建/编辑时通过 `mall-identity` API 绑定 `UNIT(WAREHOUSE)` |
| 商品默认供应商 | `catalog_spu.supplier_code` | `supply_supplier.supplier_code` | 正式建档/发布前调用 `mall-supply` API 校验未删除且合作中 |
| 供应商供货行 | `supply_supplier_offer.spu_id` | `catalog_spu.id` | 维护供货行前调用 `mall-catalog` API 校验商品有效 |
| 客服工单关联订单 | `support_ticket.order_no` | `trade_order.order_no` | 提交工单前调用 `mall-trade` API 核验订单属于当前用户/俱乐部 |
| 看板读模型构建 | `operations_*_summary` | `trade_order` / `finance_receipt` / `customer_club` | 通过定时任务或领域事件异步聚合更新，查询看板绝不触发交易写入 |

---

## 5. 评审增量修订记录（Flyway 增量脚本演进）

> 基线 `V202612121900`（122 张表）与 `V202612121901`（种子数据）已上线共享开发库并锁定，所有后续表结构演进均通过带时间戳的 Flyway 增量脚本推进，绝不修改历史基线脚本。

| 版本 | 文件 | 核心变更 | 业务表总数 |
|---|---|---|---:|
| `202612141330` | `V202612141330__supply_warehouse_and_procurement_refinements.sql` | 线下采购放宽 `supply_purchase_delivery.supplier_id` / `supply_purchase_delivery_item.unit_cost` 为可空；补齐 `supply_warehouse` 档案字段（负责人展示名+可选员工 ID、联系电话、区县、面积、租期、满仓、覆盖模式、备注）；新增 **`supply_warehouse_coverage`**（覆盖省市明细）；备货计划补快照/箱规/分仓地址/修订号 `revision`；发货/验收/调拨补幂等 `request_key`、在途流水与调拨签收差异精细化字段 | **123** |
| `202612141331` | `V202612141331__identity_customer_catalog_refinements.sql` | `identity_user` 补 `phone_verified_at`；`customer_club_order_access_grant` 补 `order_id`（按单授权）与 `expires_at`（限时授权）；`catalog_sku` 补 `sale_uom` 与 `min_sale_qty` | **123** |
| `202612141332` | `V202612141332__seed_sys_region_china_provinces_cities.sql` | 初始化 `sys_region` 全国 34 个省级行政区与核心地级市 GB/T 2260 国标编码种子 | **123** |
| `202612141537` | `V202612141537__catalog_listing_channel_and_requests.sql` | 在售货架、效果图切换业务编码关联，新增 `catalog_listing_request` | **124** |
| `202612141646` | `V202612141646__catalog_promotion_rules.sql` | 复用买赠规则表和历史 ID，新增按角色关联的 `catalog_promo_gift_rule_item` 和幂等表 `catalog_promo_gift_request` | **126** |
| `202612141725` | `V202612141725__catalog_prototype_business_numbers.sql` | 迁移货架及买赠业务编号，保留旧号别名，新增编号流水控制表 | **127** |
| `202612152000` | `V202612152000__use_business_keys_only.sql` | 在售、交易、账期合同、售后、财务及关联单据按唯一业务编码引用，迁移前核对旧 ID 与编码，保留无编号明细的内部键 | **134** |
| `202612152050` | `V202612152050__order_status_dictionaries.sql` | 在 `sys_dict_type`、`sys_dict_item` 新增[订单四类字典](07-trade-aftersale.md#4-订单展示字典)及 14 个选项，保留现有配置和订单数据 | **134** |
| `202612152060` | `V202612152060__trade_price_comment_and_cart_index.sql` | 明确报价原额不含运费，保留购物车唯一索引并移除重复普通索引 | **134** |

业务编号迁移 `V202612152000` 要求先停旧版本写入。缺少主档或编号冲突会在变更业务表之前中止。迁移完成后使用配套代码，旧应用依赖已移除的关联列。历史基线 SQL 仅记录当时结构，当前结构以完整 Flyway 迁移序列和对应版本的物理模型为准。
