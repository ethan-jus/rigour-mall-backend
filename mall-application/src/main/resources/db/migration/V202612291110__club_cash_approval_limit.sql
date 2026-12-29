-- 仅新版本在绑定现金订单时写入。历史授权及账期保持空值，旧服务仍可读写。
ALTER TABLE trade_club_order_verification
    ADD COLUMN approved_cash_amount DECIMAL(18, 2) NULL COMMENT '新俱乐部现金单首次核验的含运费应付上限（元），空值不允许销售改价';
