package com.rigour.mall.catalog.api;

import java.util.List;

/** 所属领域向订单查询开放的只读数据。 */
public interface OrderCatalogReads {
    /** 按成交 SKU 编码批量回读展示资料，空列表或编号失配不返回记录，不覆盖成交快照。 */
    List<OrderCatalogReference> references(List<String> skuCodes);
}
