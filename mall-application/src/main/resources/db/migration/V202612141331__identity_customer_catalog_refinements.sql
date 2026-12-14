-- =============================================================================
-- 增量迁移：买家手机号核验时间、俱乐部按单限时授权、商品SKU销售单位与起订量
-- 依据：2026-12-14 数据库调整清单评审定稿
-- =============================================================================

-- 1. 商城自然人用户主档补充手机号最近核验时间
ALTER TABLE `identity_user`
    ADD COLUMN `phone_verified_at` DATETIME(6) NULL COMMENT '手机号最近核验时间(UTC)' AFTER `verified_phone`;

-- 2. 俱乐部历史订单专项授权支持按单授权与到期自动失效
ALTER TABLE `customer_club_order_access_grant`
    ADD COLUMN `order_id` BIGINT UNSIGNED NULL COMMENT '专项授权关联订单ID(按单授权,逻辑引用trade_order.id)' AFTER `grantee_user_id`,
    ADD COLUMN `expires_at` DATETIME(6) NULL COMMENT '授权到期时间(UTC,NULL表示人工撤权前有效)' AFTER `effective_at`,
    ADD KEY `idx_club_grant_order` (`order_id`, `status`);

-- 3. 商品SKU补充销售单位与最小起订量
ALTER TABLE `catalog_sku`
    ADD COLUMN `sale_uom` VARCHAR(16) NOT NULL DEFAULT 'PIECE' COMMENT '销售单位(PIECE件/BOX箱)' AFTER `pieces_per_box`,
    ADD COLUMN `min_sale_qty` INT NOT NULL DEFAULT 1 COMMENT '最小起订数量' AFTER `sale_uom`;
