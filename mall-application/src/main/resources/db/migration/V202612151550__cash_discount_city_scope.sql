-- 市级范围为空时继续套用原现金规则的省级或全国范围。
ALTER TABLE catalog_cash_discount_rule
    ADD COLUMN city_codes_json JSON NULL COMMENT '适用收货市级行政区划编码，空数组或NULL表示已选省的全部城市';
