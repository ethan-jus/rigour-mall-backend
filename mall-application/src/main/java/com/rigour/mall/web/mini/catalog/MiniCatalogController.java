package com.rigour.mall.web.mini.catalog;

import com.rigour.mall.catalog.api.ListingCatalog;
import com.rigour.mall.catalog.api.dto.Category;
import com.rigour.mall.catalog.api.dto.Product;
import com.rigour.mall.catalog.api.dto.MiniProductDetail;
import com.rigour.mall.catalog.api.dto.ProductSearch;
import com.rigour.mall.catalog.api.enums.CatalogSort;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.usecase.catalog.MiniCatalogQueries;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "小程序商品目录")
@RestController
@RequestMapping("/api/mini/v1/catalog")
class MiniCatalogController {
    private final ListingCatalog catalog;
    private final MiniCatalogQueries queries;

    MiniCatalogController(ListingCatalog catalog, MiniCatalogQueries queries) {
        this.catalog = catalog;
        this.queries = queries;
    }

    @Operation(operationId = "catalogShopListCategories", summary = "商城商品分类目录",
            description = "返回存在有效已发布货架的启用品类。")
    @GetMapping("/categories")
    List<Category> categories() {
        return catalog.publishedCategories();
    }

    @Operation(operationId = "catalogShopListProducts", summary = "商城商品列表",
            description = "搜索已发布在售规格。DEFAULT 按货架顺序，PRICE_ASC 按售卖单价升序，HOT 按可售库存降序。首页可取前六款。")
    @GetMapping("/products")
    PageResponse<Product> products(
            @RequestParam(required = false) String categoryCode,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "DEFAULT") CatalogSort sort,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @Parameter(description = "收货省份六位编码，传城市时必填。公开现金估价只采用基础现金折扣。")
            @RequestParam(required = false) String provinceCode,
            @Parameter(description = "收货城市六位编码，提供时须属于所选省份。")
            @RequestParam(required = false) String cityCode) {
        if (categoryCode != null && categoryCode.length() > 64) {
            throw BizException.badRequest("categoryCode", "品类编码不能超过 64 个字符，请重新选择品类");
        }
        if (keyword != null && keyword.length() > 100) {
            throw BizException.badRequest("keyword", "商品搜索关键词不能超过 100 个字符");
        }
        return queries.products(new ProductSearch(categoryCode, keyword, sort, page, size), provinceCode, cityCode);
    }

    @Operation(operationId = "catalogShopGetProduct", summary = "商城商品详情",
            description = "按在售编号返回图文、规格、库存、公开现金估价及买赠进度。实际优惠、赠品和分仓以预结算及下单复核为准。")
    @GetMapping("/products/{saleProductNo}")
    MiniProductDetail product(
            @PathVariable String saleProductNo,
            @Parameter(description = "购买的售卖单位数，默认取起订量，最大 1000000。")
            @RequestParam(required = false) Integer quantity,
            @Parameter(description = "收货省份六位编码，传城市时必填。公开现金估价只采用基础现金折扣。")
            @RequestParam(required = false) String provinceCode,
            @Parameter(description = "收货城市六位编码，提供时须属于所选省份。")
            @RequestParam(required = false) String cityCode) {
        if (saleProductNo.length() > 40) {
            throw BizException.notFound("商品不存在或已下架，请返回商品列表重新选择");
        }
        return queries.product(saleProductNo, quantity, provinceCode, cityCode);
    }
}
