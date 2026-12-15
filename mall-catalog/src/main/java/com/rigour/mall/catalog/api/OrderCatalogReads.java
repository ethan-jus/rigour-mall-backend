package com.rigour.mall.catalog.api;

import java.util.List;

/** 所属领域向订单查询开放的只读数据。 */
public interface OrderCatalogReads {
    /** 批量按成交 SKU ID 回读展示资料，不覆盖成交快照。 */
    List<OrderCatalogReference> references(List<Long> ids);
}
