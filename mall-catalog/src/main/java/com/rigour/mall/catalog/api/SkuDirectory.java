package com.rigour.mall.catalog.api;

import com.rigour.mall.foundation.PageResponse;
import java.math.BigDecimal;
import java.util.List;

public interface SkuDirectory {
    /**
     * 仓储业务读取的商品规格。
     *
     * @param id 规格行主键，用于已有仓库库存接口定位。
     * @param skuCode 规格业务编码。
     * @param productCode 商品主档编号。
     * @param productName 商品主档名称。
     * @param categoryName 品类名称。
     * @param specSummary 规格摘要。
     * @param packQty 每箱所含基础件数。
     * @param salePrice 每售卖单位在售标价，单位为元，未发布时为空。
     * @param imageKey 货架封面对象键，无有效图片时为空。
     * @param unitName 商品基础单位名称。
     * @param supplierCode 默认供应商业务编号，未配置时为空。
     * @param categoryCode 品类编码，同名品类独立统计。
     * @param saleUnitMode 当前标价的售卖单位 SINGLE 或 CASE，无在售记录时为空。
     * @param boxQty 当前售卖单位所含件数，与入库批次的历史箱规分开。
     */
    record Sku(long id, String skuCode, String productCode, String productName,
               String categoryName, String specSummary, int packQty, BigDecimal salePrice,
               String imageKey, String unitName, String supplierCode, String categoryCode,
               String saleUnitMode, Integer boxQty) {}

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
