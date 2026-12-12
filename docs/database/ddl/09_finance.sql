-- 模块脚本：09_finance.sql（共 18 张表）

-- 在线支付渠道流水与幂等记录 (策略: A)
CREATE TABLE `finance_payment_txn` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `txn_no` VARCHAR(32) NOT NULL COMMENT '商户支付流水号',
    `idempotency_key` VARCHAR(64) NULL COMMENT '发起支付幂等键',
    `biz_type` VARCHAR(24) NOT NULL DEFAULT 'SALES_ORDER' COMMENT '业务类型(SALES_ORDER商城单/HAWK_RENEWAL鹰眼续约)',
    `order_id` BIGINT UNSIGNED NOT NULL COMMENT '关联业务订单ID',
    `price_version_id` BIGINT UNSIGNED NULL COMMENT '绑定报价版本ID',
    `channel` VARCHAR(24) NOT NULL COMMENT '支付渠道(WECHAT/ALIPAY/BANK_TRANSFER)',
    `channel_txn_no` VARCHAR(128) NULL COMMENT '第三方渠道流水号',
    `currency` VARCHAR(8) NOT NULL DEFAULT 'CNY' COMMENT '币种',
    `amount` DECIMAL(18,2) NOT NULL COMMENT '支付金额',
    `status` VARCHAR(32) NOT NULL DEFAULT 'PENDING' COMMENT '状态(PENDING/SUCCEEDED/CLOSED/FAILED/RECONCILE_NEEDED)',
    `paid_at` DATETIME(6) NULL COMMENT '渠道到账时间(UTC)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_finance_payment_txn_txn_no` (`txn_no`),
    UNIQUE KEY `uk_finance_payment_txn_idempotency_key` (`idempotency_key`),
    UNIQUE KEY `uk_pay_channel_txn` (`channel`, `channel_txn_no`),
    KEY `idx_pay_order` (`biz_type`, `order_id`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='在线支付渠道流水与幂等记录';

-- 在线原路退款渠道流水 (策略: A)
CREATE TABLE `finance_refund_txn` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `refund_no` VARCHAR(32) NOT NULL COMMENT '商户退款单号',
    `idempotency_key` VARCHAR(64) NULL COMMENT '退款幂等键',
    `payment_txn_id` BIGINT UNSIGNED NOT NULL COMMENT '原正向支付流水ID',
    `order_id` BIGINT UNSIGNED NOT NULL COMMENT '关联订单ID',
    `aftersale_id` BIGINT UNSIGNED NULL COMMENT '关联售后单ID(错额退款可空)',
    `channel` VARCHAR(24) NOT NULL COMMENT '退款渠道',
    `channel_refund_no` VARCHAR(128) NULL COMMENT '第三方渠道退款单号',
    `currency` VARCHAR(8) NOT NULL DEFAULT 'CNY' COMMENT '币种',
    `refund_amount` DECIMAL(18,2) NOT NULL COMMENT '退款金额',
    `reason` VARCHAR(255) NULL COMMENT '退款原因',
    `status` VARCHAR(32) NOT NULL DEFAULT 'PENDING' COMMENT '状态(PENDING/SUCCEEDED/FAILED)',
    `refunded_at` DATETIME(6) NULL COMMENT '退款到账时间(UTC)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_finance_refund_txn_refund_no` (`refund_no`),
    UNIQUE KEY `uk_finance_refund_txn_idempotency_key` (`idempotency_key`),
    UNIQUE KEY `uk_refund_channel_no` (`channel`, `channel_refund_no`),
    KEY `idx_refund_order` (`order_id`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='在线原路退款渠道流水';

-- 客户订单应收账款主单 (策略: A)
CREATE TABLE `finance_receivable` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `receivable_no` VARCHAR(32) NOT NULL COMMENT '应收单号',
    `order_id` BIGINT UNSIGNED NOT NULL COMMENT '逻辑引用trade_order.id',
    `club_id` BIGINT UNSIGNED NULL COMMENT '采购俱乐部ID',
    `receivable_amount` DECIMAL(18,2) NOT NULL COMMENT '原始应收金额',
    `adjusted_amount` DECIMAL(18,2) NOT NULL DEFAULT 0.00 COMMENT '售后/少交累计调减金额',
    `received_amount` DECIMAL(18,2) NOT NULL DEFAULT 0.00 COMMENT '已核销实收金额',
    `due_date` DATE NULL COMMENT '应收到期日',
    `status` VARCHAR(32) NOT NULL DEFAULT 'OPEN' COMMENT '状态(OPEN/PARTIAL_PAID/PAID/CLOSED)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_finance_receivable_receivable_no` (`receivable_no`),
    UNIQUE KEY `uk_finance_receivable_order_id` (`order_id`),
    KEY `idx_receivable_club` (`club_id`, `status`, `due_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='客户订单应收账款主单';

-- 应收分批到期明细 (策略: A)
CREATE TABLE `finance_receivable_part` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `receivable_id` BIGINT UNSIGNED NOT NULL COMMENT '应收主单ID',
    `acceptance_id` BIGINT UNSIGNED NULL COMMENT '关联客户签收批次ID',
    `part_amount` DECIMAL(18,2) NOT NULL COMMENT '本批应收金额',
    `paid_amount` DECIMAL(18,2) NOT NULL DEFAULT 0.00 COMMENT '本批已付金额',
    `due_date` DATE NOT NULL COMMENT '本批到期日',
    `status` VARCHAR(32) NOT NULL DEFAULT 'OPEN' COMMENT '状态(OPEN/PAID/CLOSED)',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_recv_part_recv` (`receivable_id`, `due_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='应收分批到期明细';

-- 财务收款单(线上/线下打款) (策略: A)
CREATE TABLE `finance_receipt` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `receipt_no` VARCHAR(32) NOT NULL COMMENT '收款单号',
    `club_id` BIGINT UNSIGNED NULL COMMENT '付款俱乐部ID',
    `pay_channel` VARCHAR(24) NOT NULL COMMENT '收款方式(WECHAT/BANK_TRANSFER/CASH)',
    `bank_serial_no` VARCHAR(128) NULL COMMENT '银行/财务流水号',
    `amount` DECIMAL(18,2) NOT NULL COMMENT '实收金额',
    `unallocated_amount` DECIMAL(18,2) NOT NULL COMMENT '待核销余额',
    `status` VARCHAR(32) NOT NULL DEFAULT 'CONFIRMED' COMMENT '状态(CONFIRMED/REVERSED)',
    `received_at` DATETIME(6) NOT NULL COMMENT '到账时间(UTC)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_finance_receipt_receipt_no` (`receipt_no`),
    KEY `idx_receipt_club` (`club_id`, `received_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='财务收款单(线上/线下打款)';

-- 收款核销分配与全额冲回记录 (策略: A)
CREATE TABLE `finance_receipt_allocation` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `receipt_id` BIGINT UNSIGNED NOT NULL COMMENT '收款单ID',
    `receivable_id` BIGINT UNSIGNED NOT NULL COMMENT '应收单ID',
    `allocated_amount` DECIMAL(18,2) NOT NULL COMMENT '本次核销金额(冲回为负)',
    `alloc_type` VARCHAR(24) NOT NULL DEFAULT 'ALLOCATE' COMMENT '类型(ALLOCATE正向核销/REVERSE全额冲回)',
    `reversed_from_id` BIGINT UNSIGNED NULL COMMENT '被冲回的原正向分配ID(至多冲回一次)',
    `allocated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '核销时间(UTC)',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_finance_receipt_allocation_reversed_from_id` (`reversed_from_id`),
    KEY `idx_alloc_receipt` (`receipt_id`),
    KEY `idx_alloc_recv` (`receivable_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='收款核销分配与全额冲回记录';

-- 财务收款凭证附件 (策略: A)
CREATE TABLE `finance_receipt_attachment` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `receipt_id` BIGINT UNSIGNED NOT NULL COMMENT '收款单ID',
    `file_name` VARCHAR(200) NOT NULL COMMENT '原始文件名',
    `file_key` VARCHAR(512) NOT NULL COMMENT '受控凭证Key',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_rcpt_attach_rcpt` (`receipt_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='财务收款凭证附件';

-- 售后财务调减应收与退款记录 (策略: A)
CREATE TABLE `finance_after_sale_adjustment` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `aftersale_id` BIGINT UNSIGNED NOT NULL COMMENT '逻辑引用aftersale_request.id',
    `order_id` BIGINT UNSIGNED NOT NULL COMMENT '逻辑引用trade_order.id',
    `receivable_id` BIGINT UNSIGNED NULL COMMENT '应收单ID',
    `adjust_type` VARCHAR(32) NOT NULL COMMENT '处理方式(REDUCE_RECEIVABLE调减应收/REFUND_CASH原路退款)',
    `amount` DECIMAL(18,2) NOT NULL COMMENT '处理金额',
    `refund_txn_id` BIGINT UNSIGNED NULL COMMENT '关联退款流水ID',
    `status` VARCHAR(32) NOT NULL DEFAULT 'PENDING' COMMENT '状态(PENDING/COMPLETED)',
    `processed_at` DATETIME(6) NULL COMMENT '完成时间(UTC)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_afs_adj_afs` (`aftersale_id`),
    KEY `idx_afs_adj_order` (`order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='售后财务调减应收与退款记录';

-- 供应商应付账款主单 (策略: A)
CREATE TABLE `finance_supplier_payable` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `payable_no` VARCHAR(32) NOT NULL COMMENT '应付单号',
    `supplier_id` BIGINT UNSIGNED NOT NULL COMMENT '逻辑引用supply_supplier.id',
    `purchase_receipt_id` BIGINT UNSIGNED NULL COMMENT '逻辑引用supply_purchase_receipt.id',
    `payable_amount` DECIMAL(18,2) NOT NULL COMMENT '应付总额',
    `paid_amount` DECIMAL(18,2) NOT NULL DEFAULT 0.00 COMMENT '已付金额',
    `due_date` DATE NULL COMMENT '应付到期日',
    `status` VARCHAR(32) NOT NULL DEFAULT 'OPEN' COMMENT '状态(OPEN/PARTIAL_PAID/PAID/CLOSED)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_finance_supplier_payable_payable_no` (`payable_no`),
    KEY `idx_payable_supplier` (`supplier_id`, `status`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='供应商应付账款主单';

-- 供应商付款记录 (策略: A)
CREATE TABLE `finance_supplier_payment` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `payment_no` VARCHAR(32) NOT NULL COMMENT '付款单号',
    `payable_id` BIGINT UNSIGNED NOT NULL COMMENT '应付主单ID',
    `supplier_id` BIGINT UNSIGNED NOT NULL COMMENT '供应商ID',
    `amount` DECIMAL(18,2) NOT NULL COMMENT '本次付款金额',
    `bank_serial_no` VARCHAR(128) NULL COMMENT '银行打款流水号',
    `operator_id` BIGINT UNSIGNED NOT NULL COMMENT '财务经办员工ID',
    `paid_at` DATETIME(6) NOT NULL COMMENT '付款时间(UTC)',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_finance_supplier_payment_payment_no` (`payment_no`),
    KEY `idx_sup_pay_payable` (`payable_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='供应商付款记录';

-- 供应商付款凭证附件 (策略: A)
CREATE TABLE `finance_supplier_payment_voucher` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `payment_id` BIGINT UNSIGNED NOT NULL COMMENT '供应商付款ID',
    `file_name` VARCHAR(200) NOT NULL COMMENT '原始文件名',
    `file_key` VARCHAR(512) NOT NULL COMMENT '受控凭证Key',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_sup_voucher_pay` (`payment_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='供应商付款凭证附件';

-- 供应商进项发票原件记录 (策略: A)
CREATE TABLE `finance_supplier_invoice` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `payable_id` BIGINT UNSIGNED NOT NULL COMMENT '应付主单ID',
    `supplier_id` BIGINT UNSIGNED NOT NULL COMMENT '供应商ID',
    `invoice_no` VARCHAR(64) NOT NULL COMMENT '进项发票号码',
    `invoice_amount` DECIMAL(18,2) NOT NULL COMMENT '发票金额',
    `file_key` VARCHAR(512) NOT NULL COMMENT '发票图片/PDF文件Key',
    `status` VARCHAR(32) NOT NULL DEFAULT 'UPLOADED' COMMENT '状态(UPLOADED/VERIFIED)',
    `uploaded_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '上传时间(UTC)',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_sup_inv_payable` (`payable_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='供应商进项发票原件记录';

-- 客户销项发票开票申请主单 (策略: A)
CREATE TABLE `finance_invoice_request` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `request_no` VARCHAR(32) NOT NULL COMMENT '开票申请单号',
    `user_id` BIGINT UNSIGNED NOT NULL COMMENT '申请用户ID',
    `club_id` BIGINT UNSIGNED NULL COMMENT '俱乐部ID(个人单可空)',
    `invoice_type` VARCHAR(24) NOT NULL COMMENT '票种(VAT_NORMAL普票/VAT_SPECIAL专票)',
    `title` VARCHAR(128) NOT NULL COMMENT '发票抬头',
    `tax_no` VARCHAR(64) NULL COMMENT '纳税人识别号',
    `receive_email` VARCHAR(128) NULL COMMENT '电子票接收邮箱',
    `total_amount` DECIMAL(18,2) NOT NULL COMMENT '申请开票总额',
    `status` VARCHAR(32) NOT NULL DEFAULT 'PENDING' COMMENT '状态(PENDING/NEED_SUPPLEMENT/ISSUED/REJECTED/CANCELLED)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_finance_invoice_request_request_no` (`request_no`),
    KEY `idx_inv_req_club` (`club_id`, `status`, `id`),
    KEY `idx_inv_req_user` (`user_id`, `status`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='客户销项发票开票申请主单';

-- 开票申请办理与退补资料日志(只追加) (策略: A)
CREATE TABLE `finance_invoice_request_event` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `request_id` BIGINT UNSIGNED NOT NULL COMMENT '开票申请ID',
    `event_type` VARCHAR(32) NOT NULL COMMENT '事件(SUBMIT/RETURN_FOR_INFO/RESUBMIT/ISSUE/REJECT/CANCEL)',
    `operator_id` BIGINT UNSIGNED NULL COMMENT '经办人ID',
    `remark` VARCHAR(500) NULL COMMENT '审批/退补说明',
    `occurred_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '发生时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_inv_req_ev_req` (`request_id`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='开票申请办理与退补资料日志(只追加)';

-- 开票申请关联订单及占用额 (策略: A)
CREATE TABLE `finance_invoice_order` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `request_id` BIGINT UNSIGNED NOT NULL COMMENT '开票申请ID',
    `order_id` BIGINT UNSIGNED NOT NULL COMMENT '逻辑引用trade_order.id',
    `applied_amount` DECIMAL(18,2) NOT NULL COMMENT '本单申请占用开票额',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_inv_req_ord` (`request_id`, `order_id`),
    KEY `idx_inv_ord_order` (`order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='开票申请关联订单及占用额';

-- 已开具销项蓝字与红字发票 (策略: A)
CREATE TABLE `finance_invoice_document` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `request_id` BIGINT UNSIGNED NOT NULL COMMENT '开票申请ID',
    `doc_type` VARCHAR(16) NOT NULL DEFAULT 'BLUE' COMMENT '票据方向(BLUE蓝字/RED红字冲销)',
    `invoice_no` VARCHAR(64) NOT NULL COMMENT '正式发票号码',
    `amount` DECIMAL(18,2) NOT NULL COMMENT '票面含税金额',
    `red_for_doc_id` BIGINT UNSIGNED NULL COMMENT '被红冲的原蓝字票ID',
    `status` VARCHAR(32) NOT NULL DEFAULT 'ISSUED' COMMENT '状态(ISSUED/RED_REVERSED)',
    `issued_at` DATETIME(6) NOT NULL COMMENT '开票时间(UTC)',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_finance_invoice_document_invoice_no` (`invoice_no`),
    KEY `idx_inv_doc_req` (`request_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='已开具销项蓝字与红字发票';

-- 销项发票金额逐单分摊明细 (策略: A)
CREATE TABLE `finance_invoice_document_order` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `document_id` BIGINT UNSIGNED NOT NULL COMMENT '发票ID',
    `order_id` BIGINT UNSIGNED NOT NULL COMMENT '订单ID',
    `allocated_amount` DECIMAL(18,2) NOT NULL COMMENT '分摊到本单的开票额',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_inv_doc_ord_doc` (`document_id`),
    KEY `idx_inv_doc_ord_order` (`order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='销项发票金额逐单分摊明细';

-- 销项发票原件PDF/图片版本 (策略: A)
CREATE TABLE `finance_invoice_file_version` (
    `id` BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    `document_id` BIGINT UNSIGNED NOT NULL COMMENT '发票ID',
    `version_no` INT NOT NULL DEFAULT 1 COMMENT '文件版本号',
    `file_name` VARCHAR(200) NOT NULL COMMENT '原始文件名',
    `file_key` VARCHAR(512) NOT NULL COMMENT '受控文件Key',
    `is_current` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否当前有效原件',
    `uploaded_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '上传时间(UTC)',
    `created_by` BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    PRIMARY KEY (`id`),
    KEY `idx_inv_file_doc` (`document_id`, `is_current`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='销项发票原件PDF/图片版本';
