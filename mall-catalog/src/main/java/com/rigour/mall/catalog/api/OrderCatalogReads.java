package com.rigour.mall.catalog.api;

import java.util.List;

/** 所属领域向订单查询开放的只读数据。 */
public interface OrderCatalogReads {
    /** 按成交 SKU 编码批量回读展示资料，旧订单未保存编码时传入内部 ID，不覆盖成交快照。 */
    List<OrderCatalogReference> references(List<String> skuCodes, List<Long> legacyIds);
}
