-- 后台货架分页和导出按渠道读取。保留已有的更新时间索引，兼容旧版查询。
ALTER TABLE catalog_listing
    ADD INDEX idx_listing_channel_created (channel_code, deleted, created_at, id),
    ALGORITHM=INPLACE, LOCK=NONE;
