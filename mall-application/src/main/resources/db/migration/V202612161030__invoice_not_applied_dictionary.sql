-- 未申请按开票事实推导，不写入申请表。若字典缺失或编码冲突则中止迁移。
START TRANSACTION;

INSERT INTO sys_dict_item (id, dict_type_id, dict_code, item_code, item_label, sort_order, enabled)
VALUES (14703, (SELECT id FROM sys_dict_type WHERE dict_code = 'finance_invoice_status' AND deleted = 0),
        'finance_invoice_status', 'NOT_APPLIED', '未申请', 0, 1);

-- 仅更正旧版默认备注，保留运营已维护的内容。
UPDATE sys_dict_type
SET remark = '未申请、待开票、已开票按有效申请和有效蓝票判定，内部审批进度单独保留',
    version = version + 1, updated_at = UTC_TIMESTAMP(6)
WHERE dict_code = 'finance_invoice_status' AND deleted = 0
  AND remark = '无有效申请或有效票据为空，内部审批进度不作为发票状态';

COMMIT;
