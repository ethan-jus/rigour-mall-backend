-- 历史订单不补造签署记录，原签署附件和原模板版本继续可查。
ALTER TABLE contract_order_agreement
    ADD COLUMN signed_snapshot JSON NULL
        COMMENT '签署时冻结的标题、正文及正文、手签、签后文件、负责人验证凭证和报价凭证的 SHA-256 摘要',
    ADD COLUMN signed_seal_image JSON NULL
        COMMENT '签署时企业章引用，file_key 为私桶对象键，url 固定为空串，未用章时为空';

-- 每个俱乐部、签署人组合维护一份当前授权。仅保存经核验的主体资料，不以显示名称回填。
-- 授权变更或撤销不修改历史合同，原签署依据随合同保留。
CREATE TABLE contract_signing_authority (
    id BIGINT UNSIGNED NOT NULL COMMENT '主键ID',
    club_code VARCHAR(64) NOT NULL COMMENT '俱乐部编码，逻辑关联 customer_club.club_code',
    signer_user_no VARCHAR(32) NOT NULL COMMENT '授权签署人会员编号，逻辑关联 identity_user.user_no',
    buyer_name VARCHAR(200) NOT NULL COMMENT '甲方主体全称',
    buyer_code VARCHAR(64) NOT NULL COMMENT '甲方主体登记编号',
    seller_name VARCHAR(200) NOT NULL COMMENT '乙方主体全称',
    seller_code VARCHAR(64) NOT NULL COMMENT '乙方主体登记编号',
    signer_name VARCHAR(80) NOT NULL COMMENT '签署人本人姓名',
    authorization_no VARCHAR(64) NOT NULL COMMENT '本次授权核验所依据的凭证编号',
    status VARCHAR(32) NOT NULL DEFAULT 'PENDING' COMMENT '核验状态 PENDING待核验 VERIFIED已核验 REVOKED已撤销',
    verified_at DATETIME(6) NULL COMMENT '核验通过时间（UTC），未核验时为空',
    expires_at DATETIME(6) NULL COMMENT '授权失效时间（UTC），授权未指定期限时为空',
    version BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
    created_by BIGINT UNSIGNED NULL COMMENT '创建人员工ID',
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间（UTC）',
    updated_by BIGINT UNSIGNED NULL COMMENT '更新人员工ID',
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC）',
    deleted TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除标志，0有效、1已删除',
    PRIMARY KEY (id),
    UNIQUE KEY uk_contract_authority_club_signer (club_code, signer_user_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='账期采购合同主体及本人签署授权';
