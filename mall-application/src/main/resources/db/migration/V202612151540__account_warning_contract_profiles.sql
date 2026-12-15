-- 规则主档沿用支付档位。三档下界按相邻上界计算，不落风险文案、剩余天数或次日变化的预警状态。
ALTER TABLE credit_risk_policy
    ADD COLUMN cash_discount DECIMAL(4,2) NULL COMMENT '运营维护的现金支付参考折数，实际成交须匹配有效周期规则';
ALTER TABLE credit_payment_term_option
    ADD COLUMN rule_code VARCHAR(16) NULL COMMENT '后台预警规则业务编码，A台呢及鹰眼、B快消品及其他',
    ADD UNIQUE KEY uk_credit_term_rule_code (rule_code);

CREATE TABLE credit_warning_tier (
    id BIGINT UNSIGNED NOT NULL COMMENT '预警分档主键',
    rule_code VARCHAR(16) NOT NULL COMMENT '所属账期规则编码，逻辑关联credit_payment_term_option.rule_code',
    tier_no TINYINT UNSIGNED NOT NULL COMMENT '档次，1正常、2关注、3预警',
    tier_name VARCHAR(40) NOT NULL COMMENT '风险档位显示名称',
    upper_days INT UNSIGNED NULL COMMENT '包含边界的剩余自然日上界，第一档沿用主档天数',
    color CHAR(7) NOT NULL COMMENT '十六进制颜色值',
    version BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本',
    created_by BIGINT UNSIGNED NOT NULL COMMENT '创建人员工ID，0为系统初始化',
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间（UTC）',
    updated_by BIGINT UNSIGNED NULL COMMENT '更新人员工ID',
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC）',
    deleted TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标识，0有效、1已删除',
    PRIMARY KEY (id),
    UNIQUE KEY uk_credit_warning_rule_tier (rule_code, tier_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='账期预警规则分档明细';

-- 主档只保存稳定的模板标识和标题。正文、电子章及生效时间属于版本，订单引用具体版本。
CREATE TABLE contract_template_profile (
    id BIGINT UNSIGNED NOT NULL COMMENT '合同模板主档主键',
    template_code VARCHAR(64) NOT NULL COMMENT '合同模板编码，关联contract_template_version.template_code',
    title VARCHAR(160) NOT NULL COMMENT '合同模板标题',
    version BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本，保存草稿与生效均递增',
    created_by BIGINT UNSIGNED NOT NULL COMMENT '创建人员工ID，0为系统初始化',
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间（UTC）',
    updated_by BIGINT UNSIGNED NULL COMMENT '更新人员工ID',
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC）',
    deleted TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标识，0有效、1已删除',
    PRIMARY KEY (id),
    UNIQUE KEY uk_contract_template_profile_code (template_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='订单合同模板主档';

-- 默认档位源自原型。模板确认生效前无可用合同，不能据此开通真实账期采购。
INSERT INTO contract_template_profile (id,template_code,title,created_by) VALUES
    (154001,'CT-01','台呢账期采购合同',0),(154002,'CT-02','快消品账期采购合同',0),(154003,'CT-03','组合 SKU 账期采购合同',0);
INSERT INTO credit_payment_term_option (id,term_code,term_name,rule_code,credit_days,contract_template_code,created_by) VALUES
    (154011,'APR-30','台呢及鹰眼设备','A',30,'CT-01',0),(154012,'APR-60','快消品及其他','B',60,'CT-02',0);
INSERT INTO credit_risk_policy (id,policy_version,warn_before_days,default_club_limit,cash_discount,effective_at,created_by)
    VALUES (154021,'ORDER-WARNING',3,50000.00,8.00,UTC_TIMESTAMP(6),0);
INSERT INTO credit_warning_tier (id,rule_code,tier_no,tier_name,upper_days,color,created_by) VALUES
    (154031,'A',1,'正常 / 安全',NULL,'#2F80ED',0),(154032,'A',2,'中风险 / 关注',20,'#E9B23C',0),(154033,'A',3,'高风险 / 预警',10,'#E8664C',0),
    (154034,'B',1,'正常 / 安全',NULL,'#2F80ED',0),(154035,'B',2,'中风险 / 关注',30,'#E9B23C',0),(154036,'B',3,'高风险 / 预警',10,'#E8664C',0);

INSERT INTO iam_permission (id,code,name,parent_id,view_key,scope_kind,sort_order) VALUES
    (2035,'orders.accountRules','配置账期预警规则',1014,NULL,'GLOBAL',40),
    (2036,'orders.contractTemplates','管理订单合同模板与版本',1014,NULL,'GLOBAL',50);
INSERT INTO iam_role_grant (role_id,permission_id,data_scope)
SELECT r.id,p.id,'ALL'
FROM iam_role r
JOIN iam_role_grant g ON g.role_id=r.id AND g.permission_id=1014 AND g.data_scope='ALL'
JOIN iam_permission p ON p.id IN (2035,2036)
WHERE r.code='OPERATIONS';
