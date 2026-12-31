# 09 · 财务资金、供应商应付与开票域（`mall-finance` · `finance_*`）

## 账款与开票登记

- `V202612241335` 增加 `finance_supplier_settlement`，以确认单号、采购验收单号和应付单号分别唯一关联。保留确认时合格总量与待开标记，金额、供应商及结算条件由同一事务生成的应付单保存。历史应付不回填，当前票据状态按应付及进项票查询。见[采购结算确认建应付](../architecture/财务与发票验收.md#采购结算确认建应付)。

- 由 `V202612161110`、`V202612161120` 迁移收付流水唯一键、补传时间、税率与供应商票据快照。当前设计按一张应付单登记一份进项票，重传保留原件版本。
- 订单应收以 `order_no` 关联主单，收款核销以 `receivable_no`、`receipt_no` 分摊，按未冲销的实际核销总额判断结清。财务付款登记以 `payable_no` 关联供应商应付单，凭证按 `payment_no` 关联。
- 销项申请按 `request_no` 分摊订单并占用可开余额。发票原件由进销项共用，按 `invoice_no` 与 `version_no` 唯一，替换只更换当前版本。未申请从缺少有效票据及申请推导。撤销申请保留原分摊行与经办事件。
- 单笔收款与付款流水分别唯一。财务线下开票。V202612161150 分开内部编号与选填票面号，进销项共用当前版本票面号码唯一索引。原件版本按内部编号唯一标记当前版。涉及银行流水、原件、收件资料的日志不得包含敏感正文或签名链接。
- [编号约束](00-overview.md#商城交易编号约束)将 AR、AP 账款号与 SK、FK 收付单号分开。销售支付用 ZF，关联退款用 TK，均按各自主键生成。微信交易号、银行流水和票面号码按真实凭据保留。新增收付必须有合法外部流水。发票号码缺失显示 `-`，未登记的税率在只读展示、统计和表格中按 0% 处理，不改写原票。
- 账期单收、批收及退货入账均核验原订单与已签合同。现金单凭有效成功支付自动核销。退款时先核实实购行、实签数量、成交版本、折后金额与历史处理额。未收账期冲减应收，只有历史占额单才在同一事务释放对应占额。已收且有可核实原微信支付时创建待退款任务。核对步骤详见[退换货与退款](../business/账期与售后.md#退换货与退款)。


基于 1207 后台原型（`receivable-vouchers.js`、`supplier-invoices.js`、`invoice-uploads.js`）与小程序原型（`order-invoice.js`）重构，**重点纠偏 12月11日旧 HTML 完全缺失「供应商应付账款、供应商付款凭证与进项发票」的严重遗漏**。

## 1. 核心设计要点

- 新微信账期还款流水的 `repayment_expire_at` 为独立支付截止时间（UTC），不改变合同到期日。历史及现金流水留空。索引 `idx_payment_repayment_expiry` 用于过期查单。
- `finance_payment_txn` 通过 `biz_type` 区分销售订单和鹰眼续约。销售订单存在报价版本时，用 `order_no` 与 `price_version_no` 共同定位该次报价。渠道流水号唯一防重，旧价扣款、关单后扣款或重复扣款需留痕供财务核对并原路退回。
- **客户应收与核销**：`finance_receivable` 与 `finance_receivable_part` 记录应收及到期明细，账期单按冲减后的全部剩余应收一次付清；`finance_receipt` + `finance_receipt_allocation` 记录线下/线上收款及逐单核销，支持全额冲回留痕。
- **补齐供应商应付闭环（1207 原型 16 供应商账款）**：`finance_supplier_payable`（应付主单）+ `finance_supplier_payment`（分批/全额付款）+ `finance_supplier_payment_voucher`（付款凭证）+ `finance_supplier_invoice`（进项发票原件）。
- **销项发票管理（1207 原型 17/18 待开票/已开票）**：每张商户销项票只关联一个订单，锁定该订单的可开余额（订单已完成 + 无在办售后 + 财务确认全额收款 + 可开余额充足）。

## 2. 分域 ER 图（20 张表）

```mermaid
erDiagram
    finance_receivable |o--o{ finance_after_sale_adjustment : "receivable_no 售后调额"
    finance_refund_txn |o--o{ finance_after_sale_adjustment : "refund_no 售后调额"
    finance_after_sale_adjustment ||--o{ finance_return_line : "aftersale_no 退货分摊"
    finance_invoice_document |o--o{ finance_invoice_document : "red_for_invoice_no 关联发票"
    finance_payment_txn ||--o{ finance_refund_txn : "payment_txn_no 原路退款"
    finance_refund_txn ||--o{ finance_order_refund_attempt : "refund_no 退款尝试"
    finance_invoice_request ||--o{ finance_invoice_request_event : "request_no 申请事件"
    finance_receivable ||--o{ finance_receivable_part : "receivable_no 分批到期明细"
    finance_receivable ||--o{ finance_receipt_allocation : "receivable_no 核销分配"
    finance_receipt ||--o{ finance_receipt_allocation : "receipt_no 收款分配到应收"
    finance_receipt ||--o{ finance_receipt_attachment : "receipt_no 收款凭证附件"
    finance_supplier_payable ||--o{ finance_supplier_payment : "payable_no 供应商付款记录"
    finance_supplier_payment ||--o{ finance_supplier_payment_voucher : "payment_no 付款凭证附件"
    finance_supplier_payable ||--o{ finance_supplier_invoice : "payable_no 供应商进项发票"
    finance_invoice_request ||--o{ finance_invoice_order : "request_no 申请关联订单"
    finance_invoice_request ||--o{ finance_invoice_document : "request_no 开具蓝字/红字票"
    finance_invoice_document ||--o{ finance_invoice_document_order : "invoice_no 票额逐单分摊"
    finance_invoice_document ||--o{ finance_invoice_file_version : "invoice_no 发票原件版本"

    finance_payment_txn {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(32) txn_no UK "商户支付流水号"
        varchar(24) biz_type "业务类型(SALES_ORDER商城单/HAWK_RENEWAL鹰眼续约)"
        varchar(32) order_no "业务单号，SALES_ORDER 关联 trade_order.order_no，HAWK_RENEWAL 关联 hawk_renewal_order.renewal_no"
        int price_version_no "支付绑定的报价序号，与订单号共同定位报价，逻辑关联 trade_order_price_version.version_no，可空"
        varchar(24) channel "支付渠道(WECHAT/ALIPAY/BANK_TRANSFER)"
        varchar(128) channel_txn_no "第三方渠道流水号，可空"
        varchar(8) currency "币种"
        decimal amount "DECIMAL(18,2)，支付金额"
        varchar(32) status "状态(PENDING/SUCCEEDED/CLOSED/FAILED/RECONCILE_NEEDED)"
        datetime(6) paid_at "渠道到账时间(UTC)，可空"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        bigint updated_by "BIGINT UNSIGNED，最后修改人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        datetime(6) updated_at "更新时间(UTC)"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    finance_receivable {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(32) receivable_no UK "应收单号"
        varchar(32) order_no UK "销售订单号，逻辑关联 trade_order.order_no"
        varchar(64) club_code "俱乐部编码，逻辑关联 customer_club.club_code，可空"
        decimal receivable_amount "DECIMAL(18,2)，原始应收金额"
        decimal adjusted_amount "DECIMAL(18,2)，售后/少交累计调减金额"
        decimal received_amount "DECIMAL(18,2)，已核销实收金额"
        date due_date "应收到期日，可空"
        varchar(32) status "状态(OPEN/PARTIAL_PAID/PAID/CLOSED)"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        bigint updated_by "BIGINT UNSIGNED，最后修改人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        datetime(6) updated_at "更新时间(UTC)"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    finance_receivable_part {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(32) receivable_no "应收单号，逻辑关联 finance_receivable.receivable_no"
        bigint acceptance_id "BIGINT UNSIGNED，兼容旧版客户签收批次ID，可空"
        varchar(64) acceptance_no "同订单签收回执编号，未关联时为空"
        decimal part_amount "DECIMAL(18,2)，本批应收金额"
        decimal paid_amount "DECIMAL(18,2)，本批已付金额"
        date due_date "本批到期日"
        varchar(32) status "状态(OPEN/PAID/CLOSED)"
        datetime(6) created_at "创建时间(UTC)"
        datetime(6) updated_at "更新时间(UTC)"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，未知或无员工时为空，可空"
        bigint updated_by "BIGINT UNSIGNED，更新人员工ID，未知或无员工时为空，可空"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    finance_receipt {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(32) receipt_no UK "收款单号"
        varchar(64) club_code "俱乐部编码，逻辑关联 customer_club.club_code，可空"
        varchar(24) pay_channel "收款方式(WECHAT/BANK_TRANSFER/CASH)"
        varchar(128) bank_serial_no "新增收款填实际交易或银行流水，历史可空"
        decimal amount "DECIMAL(18,2)，实收金额"
        decimal unallocated_amount "DECIMAL(18,2)，待核销余额"
        varchar(32) status "状态(CONFIRMED/REVERSED)"
        datetime(6) received_at "到账时间(UTC)"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        bigint updated_by "BIGINT UNSIGNED，最后修改人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        datetime(6) updated_at "更新时间(UTC)"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    finance_receipt_allocation {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(32) receipt_no "收款单号，逻辑关联 finance_receipt.receipt_no"
        varchar(32) receivable_no "应收单号，逻辑关联 finance_receivable.receivable_no"
        decimal allocated_amount "DECIMAL(18,2)，本次核销金额(冲回为负)"
        varchar(24) alloc_type "类型(ALLOCATE正向核销/REVERSE全额冲回)"
        bigint reversed_from_id UK "BIGINT UNSIGNED，被冲回的原正向分配ID(至多冲回一次)，可空"
        datetime(6) allocated_at "核销时间(UTC)"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint updated_by "BIGINT UNSIGNED，更新人员工ID，未知或无员工时为空，可空"
        datetime(6) updated_at "更新时间（UTC），未知历史值为空，可空"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    finance_receipt_attachment {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(32) receipt_no "收款单号，逻辑关联 finance_receipt.receipt_no"
        varchar(200) file_name "原始文件名"
        json file_ref "收款凭证引用，file_key 为私桶对象键，url 固定为空串，读取时按权限签发"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint updated_by "BIGINT UNSIGNED，更新人员工ID，未知或无员工时为空，可空"
        datetime(6) updated_at "更新时间（UTC），未知历史值为空，可空"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    finance_return_line {
        bigint id PK "财务退货分摊行主键"
        varchar(32) order_no "销售订单号 DD"
        varchar(32) aftersale_no "退货退款售后单号 SH"
        bigint item_id "原实购行主键"
        int price_version_no "原成交报价版本"
        int return_qty "本次验收合格的基础件数"
        decimal amount "DECIMAL(18,2)，本次折后金额，元"
        bigint version "并发版本"
        bigint created_by
        bigint updated_by
        datetime created_at
        datetime updated_at
        tinyint deleted
    }

    finance_after_sale_adjustment {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(32) aftersale_no "售后单号，逻辑关联 aftersale_request.aftersale_no，未发货整单撤销时为空"
        varchar(32) order_no "销售订单号，逻辑关联 trade_order.order_no"
        varchar(32) receivable_no "应收单号，逻辑关联 finance_receivable.receivable_no，可空"
        varchar(32) adjust_type "处理方式 REDUCE_RECEIVABLE 冲减应收、REFUND_CASH 退货退款、CANCEL_REFUND 未发货撤单退款"
        decimal amount "DECIMAL(18,2)，处理金额"
        varchar(32) refund_no "退款单号，逻辑关联 finance_refund_txn.refund_no，可空"
        varchar(32) status "状态(PENDING/COMPLETED)"
        datetime(6) processed_at "完成时间(UTC)，可空"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        bigint updated_by "BIGINT UNSIGNED，最后修改人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        datetime(6) updated_at "更新时间(UTC)"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    finance_supplier_payable {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(32) payable_no UK "应付单号"
        boolean invoice_pending "进项票待开标记，默认未标记，有效票据优先"
        datetime(6) invoice_pending_at "进入待开票时间（UTC），未标记或历史时间未知为空"
        varchar(64) supplier_code "供应商编码，逻辑关联 supply_supplier.supplier_code"
        varchar(32) purchase_receipt_no "采购验收单号，逻辑关联 supply_purchase_receipt.receipt_no，可空"
        decimal payable_amount "DECIMAL(18,2)，应付总额"
        decimal paid_amount "DECIMAL(18,2)，已付金额"
        date due_date "应付到期日，可空"
        varchar(32) status "状态(OPEN/PARTIAL_PAID/PAID/CLOSED)"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        bigint updated_by "BIGINT UNSIGNED，最后修改人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        datetime(6) updated_at "更新时间(UTC)"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    finance_supplier_payment {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(32) payment_no UK "付款单号"
        varchar(32) payable_no "应付单号，逻辑关联 finance_supplier_payable.payable_no"
        varchar(64) supplier_code "供应商编码，逻辑关联 supply_supplier.supplier_code"
        decimal amount "DECIMAL(18,2)，本次付款金额"
        varchar(128) bank_serial_no "新增付款填实际银行流水，历史可空"
        bigint operator_id "BIGINT UNSIGNED，财务经办员工ID"
        datetime(6) paid_at "付款时间(UTC)"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint updated_by "BIGINT UNSIGNED，更新人员工ID，未知或无员工时为空，可空"
        datetime(6) updated_at "更新时间（UTC），未知历史值为空，可空"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    finance_supplier_payment_voucher {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(32) payment_no "供应商付款单号，逻辑关联 finance_supplier_payment.payment_no"
        varchar(200) file_name "原始文件名"
        json file_ref "供应商付款凭证引用，file_key 为私桶对象键，url 固定为空串，读取时按权限签发"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint updated_by "BIGINT UNSIGNED，更新人员工ID，未知或无员工时为空，可空"
        datetime(6) updated_at "更新时间（UTC），未知历史值为空，可空"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    finance_supplier_invoice {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(32) payable_no "应付单号，逻辑关联 finance_supplier_payable.payable_no"
        varchar(64) supplier_code "供应商编码，逻辑关联 supply_supplier.supplier_code"
        varchar(64) invoice_no UK "进项发票内部唯一编号"
        decimal invoice_amount "DECIMAL(18,2)，发票金额"
        json file_ref "供应商发票文件引用，file_key 为私桶对象键，url 固定为空串，读取时按权限签发"
        varchar(32) status "已上传 UPLOADED、已核实 VERIFIED、已登记 ISSUED"
        datetime(6) issued_at "供应商票据开具时间（UTC），可空"
        varchar(128) title "供应商名称快照，可空"
        varchar(24) invoice_type "票种，可空"
        varchar(32) tax_rate "税率快照，可空"
        datetime(6) uploaded_at "上传时间(UTC)"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint updated_by "BIGINT UNSIGNED，更新人员工ID，未知或无员工时为空，可空"
        datetime(6) updated_at "更新时间（UTC），未知历史值为空，可空"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    finance_invoice_request {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(32) request_no UK "开票申请单号"
        varchar(32) user_no "用户编号，逻辑关联 identity_user.user_no"
        varchar(64) club_code "俱乐部编码，逻辑关联 customer_club.club_code，可空"
        varchar(24) invoice_type "票种(VAT_NORMAL普票/VAT_SPECIAL专票)"
        varchar(32) tax_rate "开票税率，按申请记录，可空"
        varchar(128) title "发票抬头"
        varchar(64) tax_no "纳税人识别号，可空"
        varchar(128) receive_email "电子票接收邮箱，可空"
        decimal total_amount "DECIMAL(18,2)，申请开票总额"
        varchar(32) status "状态(PENDING/NEED_SUPPLEMENT/ISSUED/REJECTED/CANCELLED)"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        bigint updated_by "BIGINT UNSIGNED，最后修改人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        datetime(6) updated_at "更新时间(UTC)"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    finance_invoice_order {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(32) request_no "开票申请单号，逻辑关联 finance_invoice_request.request_no"
        varchar(32) order_no "销售订单号，逻辑关联 trade_order.order_no"
        decimal applied_amount "DECIMAL(18,2)，本单申请占用开票额"
        datetime(6) created_at "创建时间(UTC)"
        datetime(6) updated_at "更新时间(UTC)"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，未知或无员工时为空，可空"
        bigint updated_by "BIGINT UNSIGNED，更新人员工ID，未知或无员工时为空，可空"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    finance_invoice_document {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(32) request_no "开票申请单号，逻辑关联 finance_invoice_request.request_no"
        varchar(16) doc_type "票据方向(BLUE蓝字/RED红字冲销)"
        varchar(64) invoice_no UK "发票内部唯一编号"
        decimal amount "DECIMAL(18,2)，票面含税金额"
        varchar(64) red_for_invoice_no "被红冲的蓝字发票内部编号，逻辑关联 finance_invoice_document.invoice_no，可空"
        varchar(32) status "状态(ISSUED/RED_REVERSED)"
        datetime(6) issued_at "财务登记的开票日期，转 UTC，可空"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        bigint updated_by "BIGINT UNSIGNED，最后修改人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        datetime(6) updated_at "更新时间(UTC)"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    finance_invoice_document_order {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(64) invoice_no "发票内部编号，逻辑关联 finance_invoice_document.invoice_no"
        varchar(32) order_no "销售订单号，逻辑关联 trade_order.order_no"
        decimal allocated_amount "DECIMAL(18,2)，分摊到本单的开票额"
        datetime(6) created_at "创建时间(UTC)"
        datetime(6) updated_at "更新时间(UTC)"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，未知或无员工时为空，可空"
        bigint updated_by "BIGINT UNSIGNED，更新人员工ID，未知或无员工时为空，可空"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    finance_invoice_file_version {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(64) invoice_no "发票内部编号，关联销项票据或供应商进项票"
        varchar(100) printed_no "本版票面号码，可空"
        datetime(6) issued_at "本版开具时间（UTC），可空"
        int version_no "文件版本号"
        varchar(200) file_name "原始文件名"
        json file_ref "开票文件版本引用，file_key 为私桶对象键，url 固定为空串，读取时按权限签发"
        tinyint(1) is_current "是否当前有效原件"
        datetime(6) uploaded_at "上传时间(UTC)"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint updated_by "BIGINT UNSIGNED，更新人员工ID，未知或无员工时为空，可空"
        datetime(6) updated_at "更新时间（UTC），未知历史值为空，可空"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    finance_refund_txn {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(32) refund_no UK "商户退款单号"
        varchar(32) payment_txn_no "商户支付流水号，逻辑关联 finance_payment_txn.txn_no"
        varchar(32) order_no "原支付业务单号，按 payment_txn_no 关联的支付类型区分销售订单与鹰眼续约"
        varchar(32) aftersale_no "售后单号，逻辑关联 aftersale_request.aftersale_no，可空"
        varchar(24) channel "退款渠道"
        varchar(128) channel_refund_no "第三方渠道退款单号，可空"
        varchar(8) currency "币种"
        decimal refund_amount "DECIMAL(18,2)，退款金额"
        varchar(255) reason "退款原因，可空"
        varchar(32) status "状态(PENDING/PROCESSING/SUCCEEDED/FAILED)"
        datetime(6) refunded_at "退款到账时间(UTC)，可空"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，可空"
        bigint updated_by "BIGINT UNSIGNED，最后修改人员工ID，可空"
        datetime(6) created_at "创建时间(UTC)"
        datetime(6) updated_at "更新时间(UTC)"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }

    finance_order_refund_attempt {
        bigint id PK "BIGINT UNSIGNED，尝试主键"
        varchar(32) refund_no "原退款号 TK，逻辑关联 finance_refund_txn.refund_no"
        int attempt_no "轮次，从 1 递增"
        varchar(24) status "PENDING 待处理、PROCESSING 处理中、FAILED 明确失败、SUCCEEDED 成功"
        varchar(64) failure_code "已确认未出款的渠道失败代码，可空"
        datetime(6) notified_at "本轮最近核验的渠道状态时间，UTC，可空"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人，可空"
        bigint updated_by "BIGINT UNSIGNED，更新人，可空"
        datetime(6) created_at "本轮开始时间，UTC"
        datetime(6) updated_at "更新时间，UTC"
        tinyint deleted "逻辑删除标志"
    }

    finance_invoice_request_event {
        bigint id PK "BIGINT UNSIGNED，主键ID"
        varchar(32) request_no "开票申请单号，逻辑关联 finance_invoice_request.request_no"
        varchar(32) event_type "事件(SUBMIT/RETURN_FOR_INFO/RESUBMIT/ISSUE/REJECT/CANCEL)"
        bigint operator_id "BIGINT UNSIGNED，经办人ID，可空"
        varchar(500) remark "审批/退补说明，可空"
        datetime(6) occurred_at "发生时间(UTC)"
        bigint version "BIGINT UNSIGNED，乐观锁版本号"
        bigint created_by "BIGINT UNSIGNED，创建人员工ID，未知或无员工时为空，可空"
        datetime(6) created_at "创建时间（UTC），未知历史值为空，可空"
        bigint updated_by "BIGINT UNSIGNED，更新人员工ID，未知或无员工时为空，可空"
        datetime(6) updated_at "更新时间（UTC），未知历史值为空，可空"
        tinyint(1) deleted "逻辑删除标志，0有效、1已删除"
    }
```

## 3. 关键索引与删除策略（全为策略 A：财务票据严禁删除）

- `finance_payment_txn` 以 `txn_no` 标识支付流水。`finance_refund_txn.payment_txn_no` 指向原支付流水，按其 `biz_type` 判断 `order_no` 所属业务。退货按原成交折后分摊额退款。已付款未出库的现金单经整单停发后按原实付全额退，含实收运费。
- `finance_receivable` 以 `order_no` 关联订单，以 `receivable_no` 串联到期明细、收款分摊和售后调额。
- `finance_supplier_payable` 以 `supplier_code` 定位供应商，通过 `payable_no` 串联付款单和进项发票。付款凭证按 `payment_no` 归属付款单。
- `finance_invoice_request` 以 `request_no` 关联申请事件、订单分配和发票。票据文件版本按 `invoice_no` 归档。
- `finance_invoice_document` 和 `finance_supplier_invoice` 的 `invoice_no` 各自在表内唯一且必填。`chk_issued_invoice_number` 和 `chk_supplier_invoice_number` 拒绝空串、纯空格及首尾带空格的号码。

## 退款与撤单约束

[订单退款进度迁移](../../mall-application/src/main/resources/db/migration/V202612191120__trade_order_refund_progress.sql) 增加订单汇总与每轮退款尝试。[未发货撤单迁移](../../mall-application/src/main/resources/db/migration/V202612191144__cancel_before_shipment.sql) 为整单取消保留独立来源。两者均不补写历史退款或变更历史收款金额。

| 记录 | 写入与校验 |
| --- | --- |
| `trade_order` | `refund_status VARCHAR(24)`、`refunding_amount DECIMAL(18,2)`、`refunded_amount DECIMAL(18,2)` 分别表示退款进度、在退额、累计实退额。`chk_trade_order_refund_progress` 要求同时为空或同时有值，金额非负、合计不超过原应付，状态和金额匹配。 |
| `finance_after_sale_adjustment` | `chk_cancel_refund_source` 限定仅 `CANCEL_REFUND` 缺省售后号，此时应收号和退款号必填、金额为正。唯一索引 `uk_cancel_refund_order` 限每笔订单只建一次撤单退款，正常退货仍按 SH 分笔记账。 |
| `finance_refund_txn` | 同一退款号仅一笔原路退款，关联原销售支付 ZF。待处理、处理中及失败时调整记录保持 `PENDING`。只有成功后才保存渠道退款流水、到账时间并将对应调整改为 `COMPLETED`。 |
| `finance_order_refund_attempt` | `chk_order_refund_attempt_no` 校验正主键、TK 格式与正轮次。`chk_order_refund_attempt_status` 要求待处理无渠道时间，其他状态时间不早于本轮创建时间，仅失败必填非空失败码。重试保留旧轮次并新建下一轮，不重新分摊。 |

[SalesReturns](../../mall-application/src/main/java/com/rigour/mall/usecase/finance/returns/SalesReturns.java) 持订单锁后复核原应收、核销及支付，按财务调整、TK 和有效轮次核对累计额。财务 `PENDING`、`PROCESSING` 都计在退，`SUCCEEDED` 计实退。明确失败不计在退、实退，仍保留在原退款预算内。订单进度依次判断在退 `PENDING`、明确失败 `FAILED`、部分已退 `PARTIAL` 和全额已退 `REFUNDED`。冲减应收与释放授信不计入实退。任一步校验或写入失败，订单和财务一起回滚。接口和场景详见[渠道退款与重试](../business/账期与售后.md#渠道退款与重试)。

## 业务编号与索引

以下表按 [V202612152000](../../mall-application/src/main/resources/db/migration/V202612152000__use_business_keys_only.sql) 的迁移结果列示。仅对下列各表，图中标注“可空”的字段允许 NULL，其余字段不允许 NULL。箭头表示逻辑关联，括号中的多个字段共同定位同一条记录。

| 表名 | 业务编号关联 | 主键以外的索引 |
|---|---|---|
| `finance_payment_txn` | `SALES_ORDER` 下 `order_no` → `trade_order.order_no`<br>`HAWK_RENEWAL` 下 `order_no` → `hawk_renewal_order.renewal_no`<br>销售单有报价时 `(order_no, price_version_no)` → `trade_order_price_version.(order_no, version_no)` | 唯一 `uk_finance_payment_txn_txn_no (txn_no)`<br>唯一 `uk_pay_channel_txn (channel, channel_txn_no)`<br>`idx_finance_payment_txn_order_no (order_no, price_version_no)`<br>`idx_pay_order (biz_type, order_no, status)` |
| `finance_receivable` | `order_no` → `trade_order.order_no`<br>`club_code` → `customer_club.club_code` | 唯一 `uk_finance_receivable_order_no (order_no)`<br>唯一 `uk_finance_receivable_receivable_no (receivable_no)`<br>`idx_finance_receivable_club_code (club_code)`<br>`idx_receivable_club (club_code, status, due_date)` |
| `finance_receivable_part` | `receivable_no` → `finance_receivable.receivable_no` | `idx_finance_receivable_part_receivable_no (receivable_no)`<br>`idx_recv_part_recv (receivable_no, due_date)` |
| `finance_receipt` | `club_code` → `customer_club.club_code` | 唯一 `uk_finance_receipt_receipt_no (receipt_no)`<br>`idx_finance_receipt_club_code (club_code)`<br>`idx_receipt_club (club_code, received_at)` |
| `finance_receipt_allocation` | `receipt_no` → `finance_receipt.receipt_no`<br>`receivable_no` → `finance_receivable.receivable_no` | 唯一 `uk_finance_receipt_allocation_reversed_from_id (reversed_from_id)`<br>`idx_finance_receipt_allocation_receipt_no (receipt_no)`<br>`idx_finance_receipt_allocation_receivable_no (receivable_no)` |
| `finance_receipt_attachment` | `receipt_no` → `finance_receipt.receipt_no` | `idx_finance_receipt_attachment_receipt_no (receipt_no)` |
| `finance_after_sale_adjustment` | `aftersale_no` → `aftersale_request.aftersale_no`<br>`order_no` → `trade_order.order_no`<br>`receivable_no` → `finance_receivable.receivable_no`<br>`refund_no` → `finance_refund_txn.refund_no` | 唯一 `uk_cancel_refund_order`（仅对 `CANCEL_REFUND` 限制每单一笔）<br>`idx_finance_after_sale_adjustment_aftersale_no (aftersale_no)`<br>`idx_finance_after_sale_adjustment_order_no (order_no)`<br>`idx_finance_after_sale_adjustment_receivable_no (receivable_no)`<br>`idx_finance_after_sale_adjustment_refund_no (refund_no)` |
| `finance_return_line` | `order_no` → `trade_order.order_no`，`aftersale_no` → `aftersale_request.aftersale_no`，`item_id` → `trade_order_item.id`，与 `price_version_no` 一并核对成交快照 | 唯一 `uk_return_case_line (aftersale_no, item_id)`，`idx_return_order (order_no, item_id)` |
| `finance_supplier_payable` | `supplier_code` → `supply_supplier.supplier_code`<br>`purchase_receipt_no` → `supply_purchase_receipt.receipt_no` | 唯一 `uk_finance_supplier_payable_payable_no (payable_no)`<br>`idx_finance_supplier_payable_purchase_receipt_no (purchase_receipt_no)`<br>`idx_finance_supplier_payable_supplier_code (supplier_code)`<br>`idx_payable_supplier (supplier_code, status, id)` |
| `finance_supplier_payment` | `payable_no` → `finance_supplier_payable.payable_no`<br>`supplier_code` → `supply_supplier.supplier_code` | 唯一 `uk_finance_supplier_payment_payment_no (payment_no)`<br>`idx_finance_supplier_payment_payable_no (payable_no)`<br>`idx_finance_supplier_payment_supplier_code (supplier_code)` |
| `finance_supplier_payment_voucher` | `payment_no` → `finance_supplier_payment.payment_no` | `idx_finance_supplier_payment_voucher_payment_no (payment_no)` |
| `finance_supplier_invoice` | `payable_no` → `finance_supplier_payable.payable_no`<br>`supplier_code` → `supply_supplier.supplier_code` | 唯一 `uk_finance_supplier_invoice_invoice_no (invoice_no)`<br>`idx_finance_supplier_invoice_payable_no (payable_no)`<br>`idx_finance_supplier_invoice_supplier_code (supplier_code)` |
| `finance_invoice_request` | `user_no` → `identity_user.user_no`<br>`club_code` → `customer_club.club_code` | 唯一 `uk_finance_invoice_request_request_no (request_no)`<br>`idx_finance_invoice_request_club_code (club_code)`<br>`idx_finance_invoice_request_user_no (user_no)`<br>`idx_inv_req_club (club_code, status, id)`<br>`idx_inv_req_user (user_no, status, id)` |
| `finance_invoice_order` | `request_no` → `finance_invoice_request.request_no`<br>`order_no` → `trade_order.order_no` | 唯一 `uk_inv_req_ord (request_no, order_no)`<br>`idx_finance_invoice_order_order_no (order_no)`<br>`idx_finance_invoice_order_request_no (request_no)` |
| `finance_invoice_document` | `request_no` → `finance_invoice_request.request_no`<br>`red_for_invoice_no` → `finance_invoice_document.invoice_no` | 唯一 `uk_finance_invoice_document_invoice_no (invoice_no)`<br>`idx_finance_invoice_document_red_for_invoice_no (red_for_invoice_no)`<br>`idx_finance_invoice_document_request_no (request_no)` |
| `finance_invoice_document_order` | `invoice_no` → `finance_invoice_document.invoice_no`<br>`order_no` → `trade_order.order_no` | `idx_finance_invoice_document_order_invoice_no (invoice_no)`<br>`idx_finance_invoice_document_order_order_no (order_no)` |
| `finance_invoice_file_version` | `invoice_no` → `finance_invoice_document.invoice_no` | `idx_finance_invoice_file_version_invoice_no (invoice_no)`<br>`idx_inv_file_doc (invoice_no, is_current)` |
| `finance_order_refund_attempt` | `refund_no` → `finance_refund_txn.refund_no` | 唯一 `uk_order_refund_attempt (refund_no, attempt_no)` |
| `finance_refund_txn` | `payment_txn_no` → `finance_payment_txn.txn_no`<br>`order_no` 按原支付的 `biz_type` 关联 `trade_order.order_no` 或 `hawk_renewal_order.renewal_no`<br>`aftersale_no` → `aftersale_request.aftersale_no` | 唯一 `uk_finance_refund_txn_refund_no (refund_no)`<br>唯一 `uk_refund_channel_no (channel, channel_refund_no)`<br>`idx_finance_refund_txn_aftersale_no (aftersale_no)`<br>`idx_finance_refund_txn_order_no (order_no)`<br>`idx_finance_refund_txn_payment_txn_no (payment_txn_no)`<br>`idx_refund_order (order_no, status)` |
| `finance_invoice_request_event` | `request_no` → `finance_invoice_request.request_no` | `idx_finance_invoice_request_event_request_no (request_no)`<br>`idx_inv_req_ev_req (request_no, id)` |

### 销项票有效占用与退货清算核对

本轮无表结构变更。由 `finance_invoice_order` 按订单汇总有效申请金额。已开蓝票还要逐单核对 `finance_invoice_document_order` 的唯一分摊及金额。内部查询结果 `allocationValid` 为实时计算值，不新增物理字段。查询不到完整展示行不代表额度释放。红冲同时核对 `request_no`、`red_for_invoice_no`、有效状态、唯一张数与全额。票面号码选填，不能用内部票号代填。

已开申请（`ISSUED`）仍有关联订单时，蓝票缺失、被软删或仅标记为 `RED_REVERSED` 而无唯一有效全额红票，均保留原申请占用并返回 `allocationValid=false`。订单与发票列表仍只展示有效票据。待开、待补资料申请可在未出票时正常占用，登记时排除当前申请自身的占用。确认全额红冲后才解除原蓝票对应占用。

首次退货清算通过售后公开接口按验收事件与明细去重，按原成交行累计，订单锁内保存调整、分摊及退款尝试。原有相同售后号重复通知只读取已登记结果。历史缺少原始快照、税率和票面凭据时不按现行主档回填。

同时从有效蓝票的订单分摊反查申请。仅存票据分摊而原申请或其分摊断链时，该订单的分摊校验失败，禁止重复开票与提前退款。异常占用金额优先取现存申请，缺失时保留票据记录值，不将两个来源相加，不据此自动修复历史数据。

待开或待补资料的申请若已关联蓝票，也要核对红冲依据。仅将蓝票标成已红冲不能释放原占用，原申请尚未关账也不能据此重复申请。待开且未出票的正常申请仍可登记。

退款汇总按授权订单号定位，再按商户支付流水号核对原支付。无法取得原支付、原销售支付被删除或指向另一订单时，退款不计入实退，订单标记退款异常并阻止按原价开票。明细不返回未核实归属的流水。原支付明确属于其他业务时，仍按业务类型隔离。此次未改表结构、索引或历史数据。

## 发票唯一性、应付历史与退货复核

- V202612211226 对 finance_invoice_document 的有效已开蓝票按 request_no 设条件唯一索引。冲突需核实凭证后处理，不自动去重。finance_invoice_file_version.file_size 存原件实际字节数，旧版未知留空。
- V202612211227 在 finance_supplier_payable 保存 settlement_mode_snapshot、tax_rate_snapshot、invoice_type_snapshot 和 terms_recorded_at。收到真实确认凭据时记录，不回填未知历史。“待开票”按显式待开标记并排除有效进项票判断，按应付单去重，不创建虚构的销项申请。
- V202612211320 新增 finance_return_posting。以 aftersale_no 唯一对应核收清算待办，order_no 追溯原单，按 status、deleted、next_at、id 找到期记录，version 防覆盖。WAITING 等待，POSTED 已入账，REVIEW 需核对。已入账不代表已退款。重放仍复核原支付、退货收货和库存依据。同一售后单的实购行先收齐时建立待办，赠品后到时按原订单号与售后单号复用该待办，不新增清算。读取转人工标记时以订单号和本单待核对的退货售后编号共同过滤，仅查询未删除的 `REVIEW` 待办。空编号列表不返回数据，已有财务调整优先。
- 查询退款轮次时如遇数据库时间回拨，仅在本次调整金额、退款主单、最新轮次状态及回执写入时间彼此印证时，保留已受理或已明确失败的轮次。处理中、失败和已退款分别核验。回执写入的时间限制不变。建立下一轮前在同一事务内复核上一轮明确失败且其回执时间不晚于当前数据库时间，暂不满足时保留原轮次。
- 发布顺序先后端再管理端。回退应用时保留增量表、列、索引与已产生业务记录，先核对在途待办和退款，禁止删除待办或重放出款。


### 销项票单订单约束

新写入的每个申请号在 `finance_invoice_order` 对应一行，每个销项发票内部编号在 `finance_invoice_document_order` 对应同一个订单的一行。申请和开票都核对唯一关联，金额须等于原申请金额。更正原件不更改订单或冲销账款。历史多关联保留审计和占额，待开申请可按权限撤销后分开重提。不得截断旧记录、按当前主档重算或给订单号新增全局唯一限制。已有历史多关联数据，保留组合索引，通过写入时校验和申请锁控制。供应商进项票仍关联应付账款。

### 进项票待登记查询

V202612310950 增加可空的 `invoice_pending_at`，在建账时明确要求待开或后续首次标记待开时随业务写入。历史不回填。仅当原结算记录匹配应付单和采购验收单且明确要求待开时，旧单可按应付创建时间排序。

V202612221012 为应付增加 invoice_pending，默认 0，约束仅接受 0 或 1，索引 idx_payable_invoice_pending 覆盖标记、删除标志和主键。迁移不推断历史待开记录。上游有明确待开依据时，在原有事务内调用 FinanceLedgers.markInvoicePending，传应付编号、供应商编码、当前版本和经办人。只允许同一供应商且未关闭、未收票的应付，重复标记不重复升版。登记时清除标记并同事务保存进项及文件，失败回滚。未接到明确待开通知的应付可从供应商账款直接登记。

待开票仅取已标记的有效应付，排除同一应付编号、同一供应商已有有效进项票的账款。AP 是关联和首次登记的业务键，没有销项申请或订单关系。保存后重新核对真实进项票和文件版本。原件版本的上传人按创建审计信息批量查询，仅向获授权的详情提供 uploadedByName，旧版查不到时返回空值。

### 签收明细及应收分期的签收编号

[V202612221010](../../mall-application/src/main/resources/db/migration/V202612221010__acceptance_business_links.sql) 为 `trade_delivery_acceptance_item` 和 `finance_receivable_part` 增加可空的 `acceptance_no`，分别建立 `idx_acceptance_item_no (acceptance_no, deleted)` 和 `idx_receivable_part_acceptance_no (acceptance_no)`。编号取自 `trade_delivery_acceptance.acceptance_no`。同一签收回执可有多行实购或赠品，也可以没有对应的应收分期。分期未关联签收、原回执未采集编号时不推测编号，不新建分期，不变更应收金额、账期和核销结果。

1. 升级前执行迁移首段校验。出现多行错误时，单独执行 `checked_links` 内的查询，排查孤立签收引用或应收与签收不属于同一订单的历史关联。确认真实关系后再升级，禁止按时间或金额猜测。
2. 一期保留旧列供滚动部署和售后读取，交易新签收在同一事务中写入主单编号及兼容键。重放先核对签收号与批次号，再核对明细。关联始终使用相同的物理主从关系，已记录的编号必须与主单逐字节一致。矛盾行不计入赠品签收，异常批次不能用于开票。暂不启用按签收自动拆分应收。
3. 升级后执行下列只读校验。两项异常数均应为零。可补编号数应在回填后归零，滚动期间仍运行的旧版可能继续写入仅含旧键的明细。旧实例下线后须再核对并用后续迁移补齐。二期需确认售后及其他依赖全部完成编号改造后才可移除兼容键。
4. 如需回滚，切回上一版应用，保留两列、索引和所有已写业务记录。旧版继续使用原关联，勿删列或修改 Flyway 历史。

```sql
SELECT 'trade_delivery_acceptance_item' AS source_table,
       COUNT(CASE WHEN a.id IS NULL OR (i.acceptance_no IS NOT NULL AND
             NOT (BINARY i.acceptance_no <=> BINARY a.acceptance_no)) THEN 1 END) AS invalid_count,
       COUNT(CASE WHEN i.acceptance_no IS NULL AND TRIM(a.acceptance_no) <> '' THEN 1 END) AS missing_count
FROM trade_delivery_acceptance_item i
LEFT JOIN trade_delivery_acceptance a ON a.id = i.acceptance_id
UNION ALL
SELECT 'finance_receivable_part',
       COUNT(CASE WHEN a.id IS NULL OR r.id IS NULL OR a.order_no IS NULL OR r.order_no IS NULL
             OR BINARY a.order_no <> BINARY r.order_no OR (p.acceptance_no IS NOT NULL AND
             NOT (BINARY p.acceptance_no <=> BINARY a.acceptance_no)) THEN 1 END),
       COUNT(CASE WHEN p.acceptance_no IS NULL AND TRIM(a.acceptance_no) <> '' THEN 1 END)
FROM finance_receivable_part p
LEFT JOIN finance_receivable r ON r.receivable_no = p.receivable_no
LEFT JOIN trade_delivery_acceptance a ON a.id = p.acceptance_id
WHERE p.acceptance_id IS NOT NULL OR p.acceptance_no IS NOT NULL;
```

### finance_invoice_reversal_receipt

V202612241635 新增商户红冲回执表。receipt_no、red_no、重开申请号 reopened_request_no 分别唯一，同一 blue_no 和 blue_version 只允许一次登记。以 request_no、order_no 对应原申请及订单，blue_printed_no、blue_version 保留核验时的票面号及申请版本。amount 为正数，红票及其分摊为负数，issued_on 为北京开票日期。历史红票不回填。

V202612241645 为红冲回执增加原因和红票文件摘要。发票原件表按独立红票编号保存文件，保留原蓝票原件。新增两项财务按钮权限，未批量调整已有角色。全冲后新申请号仅允许从空值写入一次，重放不修改申请状态。
