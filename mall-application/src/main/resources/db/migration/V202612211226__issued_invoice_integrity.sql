-- 一张申请只对应一张在用蓝票。若存量数据冲突，停止迁移并交由财务核实，不猜测或删除历史凭据。
CREATE UNIQUE INDEX uk_invoice_issued_blue_request ON finance_invoice_document
    ((CASE WHEN doc_type = 'BLUE' AND status = 'ISSUED' AND deleted = 0 THEN request_no ELSE NULL END));

-- 按原件版本记录实际字节数。历史版本无可靠大小时留空，读取不访问私桶。
ALTER TABLE finance_invoice_file_version
    ADD COLUMN file_size INT UNSIGNED NULL COMMENT '本版原件的字节数，历史未记录为空';
