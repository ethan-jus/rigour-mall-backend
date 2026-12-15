package com.rigour.mall.catalog.api;

import com.rigour.mall.foundation.PageResponse;
import java.math.BigDecimal;
import java.util.List;

public interface SkuDirectory {
    record Sku(long id, String skuCode, String productCode, String productName,
               String categoryName, String specSummary, int packQty, BigDecimal salePrice,
               String imageKey, String unitName, Long supplierId) {}

    /** 搜索当前可用于入库与提报的有效规格。分页越界时拒绝。 */
    PageResponse<Sku> search(String keyword, int page, int size);

    /** 批量解析有效规格，不返回停用项。 */
    List<Sku> active(List<Long> ids);

    /** 按编码批量核对入库行，仅返回有效规格。 */
    List<Sku> byCodes(List<String> codes);

    /** 受控商品图片必须来自商品画廊。 */
    boolean hasImage(String key);

    /** 已有库存仍须可识别停售或停用的商品。 */
    List<Sku> inventory(List<Long> ids);
}
