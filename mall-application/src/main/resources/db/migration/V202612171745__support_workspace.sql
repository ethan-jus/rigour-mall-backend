-- 02B 仅登记按钮权限。普通角色由管理员按需授权。
SET @support_guard = (
    SELECT 1 UNION ALL SELECT 2 WHERE NOT EXISTS (
        SELECT 1 FROM iam_permission WHERE id = 1004 AND code = 'customerService'
          AND parent_id IS NULL AND scope_kind = 'GLOBAL' AND deleted = 0
    ) OR EXISTS (
        SELECT 1 FROM iam_permission WHERE id BETWEEN 2901 AND 2906 OR code IN
        ('customerService.accept','customerService.assign','customerService.reply',
         'customerService.note','customerService.resolve','customerService.settings')
    ) OR EXISTS (SELECT 1 FROM iam_role_grant WHERE permission_id BETWEEN 2901 AND 2906)
);

ALTER TABLE support_ticket
    ADD public_version BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '客户可见版本，内部备注不递增',
    ADD public_updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '客户可见更新时间 UTC',
    ADD result_at DATETIME(6) NULL COMMENT '最近提交处理结果时间 UTC';
UPDATE support_ticket SET public_version = version, public_updated_at = updated_at, updated_at = updated_at;

ALTER TABLE support_ticket_message
    MODIFY sender_name VARCHAR(200) NOT NULL COMMENT '发送人名称快照',
    ADD message_kind VARCHAR(16) NOT NULL DEFAULT 'MESSAGE' COMMENT 'MESSAGE/NOTE/RESULT/CONFIRMATION/REOPEN';
UPDATE support_ticket_message SET message_kind = 'NOTE' WHERE visibility = 'INTERNAL';

ALTER TABLE support_setting
    ADD nickname VARCHAR(40) NOT NULL DEFAULT '客服小盖' COMMENT '客服展示昵称',
    ADD online TINYINT(1) NOT NULL DEFAULT 0 COMMENT '人工设置的展示状态',
    ADD response_note VARCHAR(1000) NOT NULL DEFAULT '请以客服实际回复为准，不承诺固定响应时间。' COMMENT '响应说明',
    MODIFY hotline_phone VARCHAR(60) NULL COMMENT '展示热线',
    MODIFY welcome_message VARCHAR(1000) NULL COMMENT '欢迎语';
-- 仅替换未修改过的初始化占位数据，不将演示热线公布给客户。
UPDATE support_setting SET service_hours = '09:00 - 21:00', hotline_phone = NULL,
    welcome_message = '您好，请描述遇到的问题。提交后生成工单，状态为待客服受理。'
WHERE id = 1 AND version = 1 AND service_hours = '工作日 09:00 - 18:00'
  AND hotline_phone = '400-000-0000' AND welcome_message = '您好，欢迎联系瑞盖体育商城客服，请问有什么可以帮您？';

CREATE TABLE support_request (
    id BIGINT UNSIGNED NOT NULL COMMENT '请求记录主键',
    actor_type VARCHAR(16) NOT NULL COMMENT 'STAFF/CUSTOMER',
    actor_id BIGINT UNSIGNED NOT NULL COMMENT '账号或会员主键',
    request_key VARCHAR(80) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '客户端重试键',
    fingerprint CHAR(64) NOT NULL COMMENT '操作参数摘要',
    target_id BIGINT UNSIGNED NOT NULL COMMENT '工单或设置主键',
    action_code VARCHAR(16) NOT NULL COMMENT '操作类型',
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '操作时间 UTC',
    version BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '记录版本',
    created_by BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    updated_by BIGINT UNSIGNED NULL COMMENT '更新人员工ID',
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '更新时间 UTC',
    deleted TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除',
    PRIMARY KEY (id),
    UNIQUE KEY uk_support_request (actor_type,actor_id,request_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='客服写入幂等记录，与业务操作在同一事务提交';

INSERT INTO iam_permission (id, code, name, parent_id, view_key, scope_kind, sort_order) VALUES
(2901,'customerService.accept','接单',1004,NULL,'GLOBAL',50),
(2902,'customerService.assign','分配工单',1004,NULL,'GLOBAL',60),
(2903,'customerService.reply','发送回复',1004,NULL,'GLOBAL',70),
(2904,'customerService.note','保存内部备注',1004,NULL,'GLOBAL',80),
(2905,'customerService.resolve','提交处理结果',1004,NULL,'GLOBAL',90),
(2906,'customerService.settings','保存客服设置',1004,NULL,'GLOBAL',100);
