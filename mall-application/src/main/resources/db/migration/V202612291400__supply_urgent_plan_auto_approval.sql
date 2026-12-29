-- 只转换有有效订单履约关联的系统待审计划，保留原提报信息，不补造员工审批记录。
UPDATE supply_stock_plan p
JOIN supply_fulfillment_line l ON l.urgent_plan_id = p.id AND l.deleted = 0
JOIN supply_fulfillment_task t ON t.id = l.task_id AND t.deleted = 0 AND t.status <> 'CANCELLED'
JOIN supply_stock_plan_item i ON i.plan_id = p.id
SET p.status = 'APPROVED', p.version = p.version + 1, p.updated_by = NULL,
    i.approved_qty = i.requested_qty
WHERE p.status = 'PENDING_REVIEW' AND p.applicant_id IS NULL AND p.deleted = 0;
