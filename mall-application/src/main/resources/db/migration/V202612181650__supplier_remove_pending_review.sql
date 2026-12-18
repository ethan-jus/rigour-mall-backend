-- 原待审核档案没有确认合作的依据。保留独立启停标记、报价及其余档案资料。
UPDATE supply_supplier
SET cooperation_status = 'PAUSED', version = version + 1, updated_by = NULL
WHERE cooperation_status IN ('PENDING_REVIEW', 'PENDING');

-- 沿用字典的逻辑删除约定，保留其他业务字典中同名的状态。
UPDATE sys_dict_item
SET enabled = 0, deleted = 1, version = version + 1, updated_by = NULL
WHERE dict_code = 'supplier_status' AND item_code IN ('PENDING_REVIEW', 'PENDING') AND deleted = 0;

-- 历史终止档案仍可查询，列表与导出按停止合作展示。
ALTER TABLE supply_supplier
    ADD CONSTRAINT chk_supplier_cooperation_status
    CHECK (cooperation_status IN ('COOPERATING', 'PAUSED', 'TERMINATED'));
