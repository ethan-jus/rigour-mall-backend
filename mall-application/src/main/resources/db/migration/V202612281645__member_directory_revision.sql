ALTER TABLE identity_user
    ADD COLUMN profile_revision BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '会员修改后台共用资料的增量版本';
