-- 仅新俱乐部现金单写入下单首价。旧单继续按原短信核验记录判断，历史数据不补写。
ALTER TABLE trade_order_submission
    ADD COLUMN initial_club_cash_amount DECIMAL(18, 2) NULL COMMENT '俱乐部免短信现金单首次提交的含运费应付上限（元）';
