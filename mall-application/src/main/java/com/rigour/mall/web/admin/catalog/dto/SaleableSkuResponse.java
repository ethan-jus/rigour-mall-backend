package com.rigour.mall.web.admin.catalog.dto;

import com.rigour.mall.catalog.api.dto.SaleableProductRow;
import com.rigour.mall.catalog.api.enums.SaleUnitMode;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

/** 新增在售商品可查看的启用规格，已添加的规格不得再次绑定。 */
public record SaleableSkuResponse(
        @Schema(description = "规格编码，新增时与商品编码配对提交") String skuCode,
        @Schema(description = "规格说明") String spec,
        @Schema(description = "每个基础单位的销售价格，单位为元") BigDecimal baseSalePrice,
        @Schema(description = "默认每箱所含基础单位数") int defaultPackQty,
        @Schema(description = "规格起订量") int minSaleQty,
        @Schema(description = "默认售卖方式，SINGLE 单个，CASE 整箱") SaleUnitMode saleUnitMode,
        @Schema(description = "是否已有未删除的货架记录，包含待发布和停售") boolean alreadyListed) {

    static SaleableSkuResponse from(SaleableProductRow row) {
        return new SaleableSkuResponse(row.skuCode(), row.spec(), row.baseSalePrice(), row.defaultPackQty(),
                row.minSaleQty(), row.saleUnitMode(), row.alreadyListed());
    }
}
