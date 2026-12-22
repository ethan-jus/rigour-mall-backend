-- 仅登记退款失败重试动作权限，并授予当前拥有审核售后权限的角色；不新建角色，不改变已有授权范围。
-- 守卫复用既有迁移做法：父级或被授权来源异常、目标编号/编码已占用时使迁移失败，避免复用历史授权。
SET @refund_retry_guard = (
    SELECT 1 UNION ALL
    SELECT 2 WHERE NOT EXISTS (
        SELECT 1 FROM iam_permission WHERE id = 1014 AND CAST(code AS BINARY) = 'orders'
            AND scope_kind = 'GLOBAL' AND parent_id IS NULL AND deleted = 0
    ) OR NOT EXISTS (
        SELECT 1 FROM iam_permission WHERE id = 28103 AND CAST(code AS BINARY) = 'orders.afterSaleReview'
            AND scope_kind = 'GLOBAL' AND deleted = 0
    ) OR EXISTS (
        SELECT 1 FROM iam_permission WHERE id = 28109 OR code = 'orders.refundRetry'
    ) OR EXISTS (
        SELECT 1 FROM iam_role_grant WHERE permission_id = 28109
    )
);

INSERT INTO iam_permission (id, code, name, parent_id, scope_kind, sort_order)
VALUES (28109, 'orders.refundRetry', '退款失败重试', 1014, 'GLOBAL', 150);

INSERT IGNORE INTO iam_role_grant (role_id, permission_id, data_scope)
SELECT role_id, 28109, data_scope FROM iam_role_grant WHERE permission_id = 28103;
