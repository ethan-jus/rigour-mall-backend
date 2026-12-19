-- 已付款整单撤销以原订单为来源，不伪造退货申请。其他调整必须保留原售后编号。
ALTER TABLE finance_after_sale_adjustment
    MODIFY COLUMN aftersale_no VARCHAR(32) NULL COMMENT '来源售后编号，未发货整单撤销时为空',
    MODIFY COLUMN adjust_type VARCHAR(32) NOT NULL COMMENT 'REDUCE_RECEIVABLE 冲减应收，REFUND_CASH 退货退款，CANCEL_REFUND 未发货撤单退款',
    ADD CONSTRAINT chk_cancel_refund_source CHECK (
        (adjust_type = 'CANCEL_REFUND' AND aftersale_no IS NULL AND amount > 0
            AND receivable_no IS NOT NULL AND refund_no IS NOT NULL)
        OR (adjust_type <> 'CANCEL_REFUND' AND aftersale_no IS NOT NULL)),
    ADD UNIQUE KEY uk_cancel_refund_order ((CASE WHEN adjust_type = 'CANCEL_REFUND' THEN order_no END));
