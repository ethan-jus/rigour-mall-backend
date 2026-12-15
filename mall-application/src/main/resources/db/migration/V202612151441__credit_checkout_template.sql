-- 账期档位需要明确配置合同模板，按模板业务编码逻辑关联合同域。
ALTER TABLE credit_payment_term_option
    ADD COLUMN contract_template_code VARCHAR(64) NULL COMMENT '合同模板业务编码，逻辑引用contract_template_version.template_code；未配置时不支持小程序账期结算';
