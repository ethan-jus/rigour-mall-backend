# 主档字段与公共字典

系统管理 → 数据字典（/system/dictionaries）通过菜单权限 dictionaries 进入。新增、编辑、启停分别授权 dictionaries.create、dictionaries.edit、dictionaries.status。涉及订单的字典另需订单全局数据范围。普通角色按需授权。

## 接口

基地址为 `/api/admin/v1/system/dicts`。使用后台登录凭据，写请求附幂等键。

| 方法和路径 | 用途 |
| --- | --- |
| GET ?codes=supplier_type,settlement_mode | 获取可选项。传 history=true 同时返回已停用项，仅供历史回显 |
| GET /manage | 获取可管理的字典及明细、流程限制与编码长度 |
| POST /manage、PUT /manage/{id} | 维护类型，字段为 code、name、remark、enabled |
| POST /manage/{groupId}/items、PUT /manage/{groupId}/items/{id} | 维护字典项，字段为 code、label、sortOrder、enabled，结算方式额外传 days |

编辑和启停携带读取时的 version，冲突后重新加载。编码创建后固定。停用保留历史值，禁止新引用。修改显示名称会影响历史展示，含义变化应新增编码并停用旧项。涉及流程判断的状态只能改名和排序。新增自定义字典后，业务页面按编码接入查询和校验。

## 系统账号

`iam_account_status` 为固定流程字典，初始值为 `ENABLED` 启用和 `DISABLED` 停用。账号页按已有 `accounts` 权限读取，管理需账号全局范围及字典管理权限。仅允许维护显示名、说明和排序。新增、筛选、列表、详情与导出使用同一组名称，修改名称不会改变登录资格。

## 供应商、商品和品类

- 供应商全称必填。合作中要求简称、18 位字母数字信用代码和至少一条有效报价。启用状态由合作状态决定。联系人、银行和资质按行校验。
- 类型、等级、行业、来源、联系人类型、证照类型、结算方式、开票类型、税率、交付方式按字典校验。账期在选择时取字典值，编辑原记录时保留原约定。品类、商品、报价单位取业务档案。
- 新增和变更报价按北京时间校验到期日。未改动的历史长期报价保留。报价的业务有效性由商品、规格、单位、启用状态和起止日期决定。
- 手工新增品类时，名称、简称、别名、状态、品类图、描述、排序号、默认供应商必填。供应商须已启用且合作中。品类 ID 与编码在保存时生成。批量导入仍可仅填名称建立草稿。商品名称、已启用并发布的品类、主单位及规格必填。主辅单位、销售方式、税率读取字典，辅助单位存在时校验换算比例。
- 变更字段时同步核对表单、保存与启停、导入模板、导出和历史数据。回归用例见 MasterDataWorkflowTest 及前端 tests/master-fields.test.mjs。

## 首页 Banner

管理端按 `banners` 页面全局权限一次读取以下三组固定字典，混合请求逐组授权。维护还须有 `dictionaries` 页面及 `dictionaries.edit` 动作。允许改显示名称和选项排序，禁止手工创建这三组、改编码、新增选项或启停。分类与在售目标从公开目录选择。间隔是 3 或 5 秒的数值配置。

| 字典编码 | 用途 | 初始选项 |
| --- | --- | --- |
| `operations_banner_status` | 管理状态 | `PENDING` 待上架、`ENABLED` 已上架、`DISABLED` 已下架 |
| `operations_banner_display_phase` | 实际展示阶段 | `PENDING` 尚未发布、`SCHEDULED` 未开始、`ACTIVE` 展示中、`ENDED` 已结束、`INVALID` 暂不可用、`DISABLED` 人工停止 |
| `operations_banner_target_type` | 详情底部按钮的目标类型 | `ALL_CATEGORIES` 全部品类、`CATEGORY` 指定品类、`LISTING` 在售商品 |

相同编码按分组独立显示。后台改名不影响排期、展示资格、按钮文案或小程序路由。旧节点不识别这些权限，按[首页 Banner 发布说明](../architecture/首页Banner.md#上线前检查与回退)分阶段初始化。

## 首页公告与热销推荐

首页设置的公告页签读取公告两组固定字典，热销页签读取热销三组固定字典。规则同 Banner：仅有 `banners` 页面全局权限即可读取，维护还须有 `dictionaries` 页面及 `dictionaries.edit` 动作；只允许改显示名称和选项排序，禁止手工创建、改编码、新增选项或启停。分组和编码见[首页公告与热销](../architecture/首页公告与热销.md)。

| 字典编码 | 用途 | 初始选项 |
| --- | --- | --- |
| `operations_notice_status` | 公告管理状态 | `PENDING` 待发布、`PUBLISHED` 已发布、`OFFLINE` 已下线 |
| `operations_notice_display_phase` | 公告实际展示阶段 | `PENDING` 尚未发布、`SCHEDULED` 未开始、`ACTIVE` 展示中、`ENDED` 已结束、`OFFLINE` 人工停止 |
| `operations_hot_mode` | 热销推荐模式 | `AUTO` 按成交订单数推荐、`MANUAL` 手动配置热销商品 |
| `operations_hot_status` | 手动热销管理状态 | `PENDING` 待生效、`ENABLED` 已生效、`DISABLED` 已下线 |
| `operations_hot_display_phase` | 手动热销实际展示阶段 | `PENDING` 尚未生效、`DISABLED` 人工停止、`SCHEDULED` 未开始、`ACTIVE` 展示中、`ENDED` 已结束、`INVALID` 商品暂不可用 |

后台改名不影响排期、发布或生效资格、商品可买判断和小程序展示顺序。这五组由 [V202612211200](../../mall-application/src/main/resources/db/migration/V202612211200__operations_home_content_dictionaries.sql) 一次性初始化，种子冲突时迁移停止，不接管历史孤立项。

## 在售、订单、发票与档案中的关联记录

按功能向 `GET /api/admin/v1/system/dicts` 传 `codes`，英文逗号分隔，去重后最多 30 组。混合查询逐组授权，任一组未授权则整批返回 403。历史查询参数 `history=true` 不用于新选择。业务单据保留业务编码。下表的流程字典只允许改名和排序，禁止增减流程状态。

| 功能 | 读取范围 | 说明 |
| --- | --- | --- |
| 在售和买赠 | onSale | 一次读取 9 组业务字典和商品主辅单位，具体操作仍须对应权限 |
| 订单 | orders | 页面一次读取 26 组订单和 4 组发票字典，详情服务另取时间线事件 |
| 发票 | invoicePending、invoiceDone 或 orders | 发票状态共三项。既无有效申请也无有效蓝票时显示「未申请」，仅用于展示，不生成申请记录 |
| 用户与俱乐部关联记录 | users 或 clubs | 按页签读取 member 分组，可读发票状态与票种。查看订单或合同另需 orders |

在售页面随同业务字典传入 `product_unit,product_aux_unit` 和 `history=true`，只有主辅单位可显示停用名称，其他选择项按启用状态过滤。主单位用于基础数量和累计销量，辅助单位“箱”用于箱规。SKU 的 `sale_uom` 取值 `PIECE/BOX`，选品接口将默认值映射到货架的 `SINGLE/CASE`。货架可单独更改售卖方式，买赠门槛和赠品也有各自的计量方式。销售方式、箱规数量和单位名称分别处理。

Excel、CSV 导入兼容原始名称、业务编码与当前字典名。十列模板中的商品基础单位仅作参考，不隐式修改售卖方式。若改名后售卖方式与商品单位重名，对应行报冲突。停用单位仍可回显在历史订单、在售和导出中。调整名称不会改变价格、库存或履约。

| 字典编码 | 功能 | 初始选项 |
| --- | --- | --- |
| `catalog_listing_status` | 在售商品状态 | `ON_SALE` 在售、`OFF_SHELF` 停售、`PENDING` 待发布 |
| `catalog_listing_publishing_status` | 在售商品发布状态 | `PUBLISHED` 已发布、`UNPUBLISHED` 待发布 |
| `catalog_listing_unit_mode` | 在售商品单位方式 | `SINGLE` 单个、`CASE` 整箱 |
| `catalog_listing_import_mode` | 在售商品导入方式 | `CREATE_ONLY` 仅新增、`CREATE_OR_UPDATE` 新增并更新已有数据 |
| `catalog_listing_duplicate_strategy` | 在售商品重复数据处理 | `SKIP` 跳过、`OVERWRITE` 覆盖 |
| `catalog_promotion_status` | 买赠活动状态 | `DRAFT` 未生效、`ACTIVE` 已生效、`DISABLED` 已关闭 |
| `catalog_promotion_type` | 买赠活动类型 | `PRODUCT_GIFT` 商品买赠、`DEFAULT_GIFT` 默认满额赠 |
| `catalog_promotion_enabled` | 默认买赠启用状态 | `ENABLED` 已开启、`DISABLED` 未开启 |
| `catalog_promotion_unit_mode` | 买赠商品单位方式 | `CASE` 箱、`SINGLE` 个 |
| `trade_order_status` | 订单履约状态 | `PENDING_OUTBOUND` 待出库、`PARTIAL_OUTBOUND` 部分出库、`PENDING_SIGN` 待签收、`COMPLETED` 已完成 |
| `trade_order_pay_mode` | 订单支付方式 | `CASH` 现金支付、`CREDIT` 账期支付 |
| `trade_order_payment_status` | 订单支付状态 | `UNPAID` 待支付、`PAID` 已支付、`CANCELED` 已取消 |
| `trade_order_item_status` | 订单明细商品状态 | `PENDING_OUTBOUND` 待出库、`PENDING_SIGN` 待签收、`SIGNED` 已签收、`PENDING_AFTER_SALE` 待售后、`AFTER_SALE_COMPLETED` 已售后 |
| `trade_order_type` | 订单主体类型 | `PERSONAL` 个人订单、`CLUB` 俱乐部订单 |
| `trade_order_item_kind` | 订单商品类型 | `SALE` 销售商品、`GIFT` 赠品 |
| `trade_order_node_status` | 订单节点状态 | `DONE` 已完成、`CURRENT` 当前节点、`WAITING` 待处理、`PROCESSING` 处理中、`BLOCKED` 暂缓、`REJECTED` 已驳回 |
| `trade_order_sign_status` | 订单签收状态 | `WAITING` 待签收、`PART_SIGNED` 部分签收、`SIGNED` 已签收 |
| `trade_order_delivery_method` | 订单配送方式 | `EXPRESS` 快递配送、`SELF` 自送 |
| `trade_order_leg_type` | 订单运输类型 | `WAREHOUSE_TRANSFER` 仓间调拨、`CUSTOMER_DELIVERY` 客户配送 |
| `trade_order_shipment_status` | 订单配送状态 | `SHIPPED` 已发货、`DELIVERED` 已送达、`ACCEPTED` 已签收、`EXCEPTION` 配送异常 |
| `trade_order_financial_status` | 订单财务确认状态 | `NOT_CONFIRMED` 待财务确认、`CONFIRMED` 已财务确认。现金订单仅展示映射为 `AUTO_PENDING` 待自动核销、`AUTO_SETTLED` 已自动核销，已取消且未核销显示 — |
| `trade_order_contract_status` | 订单合同签署状态 | `PENDING` 待签署、`PENDING_SIGN` 待签署、`UNSIGNED` 待签署、`SIGNED` 已签署、`CANCELED` 已取消、`CANCELLED` 已取消 |
| `trade_order_refund_status` | 订单退款状态 | `NOT_REQUIRED` 无需退款、`PROCESSING` 退款中、`SUCCESS` 已退款、`FAILED` 退款失败 |
| `trade_order_after_sale_status` | 订单售后状态 | `PENDING_REVIEW` 待审核、`PROCESSING` 处理中、`REJECTED` 已驳回、`RETURNED` 已退货、`EXCHANGED` 已换货、`CANCELED` 已取消 |
| `trade_order_after_sale_type` | 订单售后类型 | `RETURN` 退货、`EXCHANGE` 换货 |
| `trade_order_after_sale_stage` | 订单售后阶段 | `PENDING` 待售后、`DONE` 已售后、`REJECTED` 已驳回 |
| `trade_order_after_sale_result` | 订单售后结果 | `RETURN` 已登记退货、`EXCHANGE` 已登记换货 |
| `trade_order_discount_source` | 订单折扣来源 | `NONE` 无折扣、`CASH_DEFAULT` 现金优惠、`SALES_OVERRIDE` 销售设置 |
| `trade_cash_rule_status` | 现金折扣规则状态 | `ENABLED` 已生效、`DISABLED` 未生效 |
| `trade_cash_region_mode` | 现金折扣地区范围 | `NATIONWIDE` 全国、`PROVINCE` 按省份多选 |
| `trade_order_price_action` | 订单销售调价类型 | `SALES_ADJUST` 设置订单销售折扣、`SALES_RESTORE` 恢复原订单折扣 |
| `trade_credit_rule_type` | 订单支付档位类型 | `CASH` 现金即时支付、`COD` 货到付款、`CREDIT` 信用账期 |
| `trade_credit_risk_basis` | 订单内部风险计算口径 | `OVERDUE` 逾期天数、`AGING` 账龄天数 |
| `trade_credit_reminder` | 账期提醒时间 | `0` 不提醒、`3` 到期前 3 天提醒、`7` 到期前 7 天提醒，提交天数仍为整数 |
| `trade_credit_due_status` | 账期到期提示 | `OVERDUE` 已逾期、`NOT_DUE` 未到期、`SETTLED` 已结清、`FOLLOW_UP` 一级风险关注、`CONTROL` 二级风险升级、`LEGAL_REVIEW` 人工法务评估 |
| `trade_contract_template_status` | 合同模板版本状态 | `DRAFT` 已确认 · 待生效、`ACTIVE` 生效中、`RETIRED` 已停用 |
| `trade_order_event` | 订单详情时间线 | `PLACED` 已下单、`PENDING_AUTHORIZATION` 待账期授权、`CASH_RECEIVED` 现金已到账、`CONTRACT_SIGNED` 合同已签署、`RECEIVED` 客户已签收、`INVOICE_REQUESTED` 已申请开票、`CLOSED` 已关闭 |
| `finance_invoice_status` | 发票状态 | `NOT_APPLIED` 未申请、`PENDING` 待开票、`ISSUED` 已开票 |
| `finance_invoice_type` | 销项发票类型 | `VAT_NORMAL` 增值税普通发票、`VAT_SPECIAL` 增值税专用发票 |
| `finance_invoice_document_type` | 发票票据方向 | `BLUE` 蓝字发票、`RED` 红字发票 |
| `finance_receivable_status` | 订单账款 | `OPEN` 待收款、`PARTIAL_PAID` 部分收款、`PAID` 已收款、`CLOSED` 已关闭 |
| `finance_payable_status` | 供应商账款 | `OPEN` 待付款、`PARTIAL_PAID` 部分付款、`PAID` 已付款、`CLOSED` 已关闭 |
| `finance_invoice_business_type` | 发票业务类型 | `MERCHANT_ORDER` 商户订单、`SUPPLIER_PAYABLE` 供应商账款 |
| `member_order_status` | 会员订单履约状态 | `TO_SHIP` 待出库、`PARTIAL_SHIPPED` 部分出库、`SHIPPED` 待签收、`COMPLETED` 已完成 |
| `member_payment_status` | 会员订单支付状态 | `UNPAID` 待支付、`PAID` 已支付、`CANCELED` 已取消 |
| `member_sign_status` | 会员订单签收状态 | `WAITING` 未签收、`PART_SIGNED` 部分签收、`SIGNED` 已签收 |
| `member_after_sale_status` | 会员售后申请状态 | `PENDING_REVIEW` 待审核、`APPROVED` 已通过、`RETURNING` 退回中、`INSPECTING` 验收中、`COMPLETED` 已完成、`REJECTED` 已驳回、`CANCELLED` 已取消 |
| `member_after_sale_type` | 会员售后申请类型 | `RETURN_REFUND` 退货退款、`EXCHANGE` 换货 |
