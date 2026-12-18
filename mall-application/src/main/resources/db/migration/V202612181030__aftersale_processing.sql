-- MySQL DDL 会隐式提交，必须先排除权限冲突。防止意外复用历史授权或挂到错误父菜单。
SET @afs_permission_guard = (
    SELECT 1 UNION ALL
    SELECT 2 WHERE (SELECT COUNT(*) FROM iam_permission WHERE deleted = 0 AND parent_id IS NULL
        AND ((id = 1010 AND CAST(code AS BINARY) = 'warehouseDetail' AND scope_kind = 'ASSIGNED')
          OR (id = 1014 AND CAST(code AS BINARY) = 'orders' AND scope_kind = 'GLOBAL'))) != 2
        OR EXISTS (
            SELECT 1 FROM iam_permission
            WHERE id BETWEEN 28101 AND 28107
               OR code IN ('orders.afterSale', 'orders.afterSaleApply', 'orders.afterSaleReview',
                           'orders.afterSaleReturn', 'warehouseDetail.afterSale',
                           'warehouseDetail.afterSaleCheck', 'warehouseDetail.afterSaleShip')
        )
        OR EXISTS (SELECT 1 FROM iam_role_grant WHERE permission_id BETWEEN 28101 AND 28107)
);

-- 原有数据不反推签收行或仓库结果，关联为空时仅供查看。
ALTER TABLE aftersale_request_item
    ADD COLUMN item_kind VARCHAR(8) NULL COMMENT '成交行类型 SALE / GIFT，历史未知为空',
    ADD COLUMN acceptance_item_id BIGINT UNSIGNED NULL COMMENT '逻辑关联实签明细，同一批次按行占量',
    ADD COLUMN progress VARCHAR(24) NULL COMMENT '本行进度 WAITING / DIFFERENCE / RESEND / DONE',
    ADD KEY idx_afs_acceptance (acceptance_item_id, deleted);

ALTER TABLE aftersale_event
    ADD COLUMN delivery_mode VARCHAR(16) NULL COMMENT '退回或补发方式 EXPRESS / PICKUP / SELF',
    ADD COLUMN carrier VARCHAR(80) NULL COMMENT '本次交接的承运方',
    ADD COLUMN tracking_no VARCHAR(64) NULL COMMENT '本次交接的运单号';

ALTER TABLE aftersale_evidence
    ADD COLUMN event_id BIGINT UNSIGNED NULL COMMENT '所属事件，申请图片为空',
    ADD COLUMN file_id BIGINT UNSIGNED NULL COMMENT '关联受控私桶文件，历史未知为空',
    ADD UNIQUE KEY uk_afs_evidence_file (file_id);

-- 仅登记操作，不分配角色。
INSERT INTO iam_permission (id, code, name, parent_id, scope_kind, sort_order) VALUES
    (28101, 'orders.afterSale', '查看售后明细及凭证', 1014, 'GLOBAL', 110),
    (28102, 'orders.afterSaleApply', '销售代申请售后', 1014, 'GLOBAL', 120),
    (28103, 'orders.afterSaleReview', '审核售后', 1014, 'GLOBAL', 130),
    (28104, 'orders.afterSaleReturn', '登记客户退回', 1014, 'GLOBAL', 140),
    (28105, 'warehouseDetail.afterSale', '查看本仓售后明细及凭证', 1010, 'ASSIGNED', 90),
    (28106, 'warehouseDetail.afterSaleCheck', '售后实物核收', 1010, 'ASSIGNED', 100),
    (28107, 'warehouseDetail.afterSaleShip', '登记换货补发', 1010, 'ASSIGNED', 110);
