package com.rigour.mall.supply.api;

import java.util.List;
import java.util.Map;

/** 由应用层衔接商品目录。接单只按成交编码解析规格，不重算箱规或售价。 */
public interface FulfillmentCatalog {
    record Product(long id, String code, String name, String productCode, String category,
                   String spec, int packQty, String imageKey) {}

    /** 传去重后的编码。缺失或失效规格不返回，调用方须整单拒绝。 */
    Map<String, Product> products(List<String> codes);
}
