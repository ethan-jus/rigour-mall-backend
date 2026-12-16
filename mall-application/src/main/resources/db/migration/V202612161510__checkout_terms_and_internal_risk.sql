-- 移除品类 A/B 的种子配置。保留历史订单、成交快照及签约凭据，环境测试样本不在迁移里处理。
-- 旧表仅存 A/B 两组分档，内部风控直接使用策略的独立阈值。
DROP TABLE credit_warning_tier;
DELETE FROM credit_payment_term_option
 WHERE (term_code='APR-30' AND rule_code='A') OR (term_code='APR-60' AND rule_code='B');
-- 未绑定新支付方案的旧档位不能绕过新下单入口。保留既有编码，避免替换历史关联。
UPDATE credit_payment_term_option SET enabled=0, deleted=1, version=version+1,updated_by=0
 WHERE deleted=0 AND (credit_days NOT BETWEEN 1 AND 30 OR (enabled=0 AND credit_days IN (15,30) AND rule_code IS NULL));
ALTER TABLE credit_payment_term_option DROP INDEX uk_credit_term_rule_code, DROP COLUMN rule_code,
    MODIFY COLUMN credit_days INT NOT NULL COMMENT '下单日起算的自然日数，现金0天，货到付款及信用账期1至30天',
    MODIFY COLUMN term_code VARCHAR(32) NOT NULL COMMENT '支付档位唯一编号，CASH即时、COD货到付款、其余为信用账期';

ALTER TABLE credit_risk_policy
    ADD COLUMN default_term_code VARCHAR(32) NULL COMMENT '默认启用项，关联credit_payment_term_option.term_code',
    ADD COLUMN risk_basis VARCHAR(12) NULL COMMENT '内部风险口径 OVERDUE逾期天数 AGING下单日起算账龄',
    ADD COLUMN basis_confirmed TINYINT(1) NOT NULL DEFAULT 0 COMMENT '内部风控口径已确认标志',
    ADD COLUMN stage_one_days SMALLINT UNSIGNED NULL COMMENT '进入第一阶段跟进的天数（含）',
    ADD COLUMN stage_two_days SMALLINT UNSIGNED NULL COMMENT '进入第二阶段管控的天数（含）';
UPDATE credit_risk_policy SET default_term_code='NET30',risk_basis='OVERDUE',stage_one_days=45,
    stage_two_days=60,version=version+1,updated_by=0 WHERE policy_version='ORDER-WARNING';

-- 不虚构已核准合同。只有正文确认、版本生效后，小程序才提供对应非现金档位。
INSERT INTO credit_payment_term_option (id,term_code,term_name,credit_days,contract_template_code,created_by) VALUES
 (151001,'CASH','现金即时支付',0,NULL,0),(151002,'COD','货到付款',7,'CT-COD',0),
 (151003,'NET15','15天账期',15,'CT-15',0),(151004,'NET30','30天账期',30,'CT-30',0);
INSERT INTO contract_template_profile (id,template_code,title,created_by) VALUES
 (151011,'CT-COD','货到付款采购合同',0),(151012,'CT-15','15天账期采购合同',0),(151013,'CT-30','30天账期采购合同',0);
UPDATE contract_template_profile p SET p.deleted=1,p.version=p.version+1,p.updated_by=0
 WHERE p.template_code IN ('CT-01','CT-02','CT-03')
 AND NOT EXISTS (SELECT 1 FROM contract_template_version v WHERE v.template_code=p.template_code);
UPDATE sys_dict_type SET dict_name='订单支付档位类型',remark='现金即时支付、货到付款或信用账期',version=version+1
 WHERE dict_code='trade_credit_rule_type';
DELETE FROM sys_dict_item WHERE dict_code='trade_credit_rule_type' AND item_code IN ('A','B');
INSERT INTO sys_dict_type (id, dict_code, dict_name, enabled, remark) VALUES
 (163,'trade_credit_risk_basis','订单内部风险计算口径',1,'仅用于内部跟进，不改变账期或自动执行处置');
INSERT INTO sys_dict_item(id,dict_type_id,dict_code,item_code,item_label,sort_order,enabled) VALUES
 (15603,156,'trade_credit_rule_type','CASH','现金即时支付',10,1),
 (15604,156,'trade_credit_rule_type','COD','货到付款',20,1),
 (15605,156,'trade_credit_rule_type','CREDIT','信用账期',30,1),
 (16301,163,'trade_credit_risk_basis','OVERDUE','逾期天数',10,1),
 (16302,163,'trade_credit_risk_basis','AGING','账龄天数',20,1),
 (15904,159,'trade_credit_due_status','FOLLOW_UP','一级风险关注',40,1),
 (15905,159,'trade_credit_due_status','CONTROL','二级风险升级',50,1),
 (15906,159,'trade_credit_due_status','LEGAL_REVIEW','人工法务评估',60,1),
 (13603,136,'trade_order_financial_status','AUTO_PENDING','待自动核销',30,1),
 (13604,136,'trade_order_financial_status','AUTO_SETTLED','已自动核销',40,1);
UPDATE sys_dict_type SET remark='按结清情况、到期日或下单账龄提示风险，逾期90天仅提示人工法务评估',version=version+1
 WHERE dict_code='trade_credit_due_status';
ALTER TABLE contract_order_agreement MODIFY COLUMN due_date DATE NULL COMMENT '下单日起算的约定到期日';
