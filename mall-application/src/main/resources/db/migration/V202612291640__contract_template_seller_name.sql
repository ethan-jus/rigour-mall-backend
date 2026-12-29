-- 仅模板版本沿用原有的默认供货方。已签订单只读原快照，不更新历史协议。
ALTER TABLE contract_template_version
    ADD COLUMN seller_name VARCHAR(200) NOT NULL DEFAULT '瑞盖体育商城' COMMENT '本版合同乙方（供货方）名称';
