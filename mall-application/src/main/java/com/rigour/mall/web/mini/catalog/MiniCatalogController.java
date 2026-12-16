package com.rigour.mall.web.mini.catalog;

import com.rigour.mall.catalog.api.ListingCatalog;
import com.rigour.mall.catalog.api.dto.Category;
import com.rigour.mall.catalog.api.dto.Product;
import com.rigour.mall.catalog.api.dto.MiniProductDetail;
import com.rigour.mall.catalog.api.dto.ProductSearch;
import com.rigour.mall.catalog.api.enums.CatalogSort;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.usecase.catalog.ListingImageLinks;
import io.swagger.v3.oas.annotations.Operation;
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
    private final ListingImageLinks imageLinks;

    MiniCatalogController(ListingCatalog catalog, ListingImageLinks imageLinks) {
        this.catalog = catalog;
        this.imageLinks = imageLinks;
    }

    @Operation(operationId = "catalogShopListCategories", summary = "查询商城商品分类",
            description = "返回存在有效已发布货架的启用品类。")
    @GetMapping("/categories")
    List<Category> categories() {
        return catalog.publishedCategories();
    }

    @Operation(operationId = "catalogShopListProducts", summary = "查询商城商品列表",
            description = "搜索当前可购商品，支持品类过滤和按售卖单位价格升序。")
    @GetMapping("/products")
    PageResponse<Product> products(
            @RequestParam(required = false) String categoryCode,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "DEFAULT") CatalogSort sort,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        if ((categoryCode != null && categoryCode.length() > 64) || (keyword != null && keyword.length() > 100)) {
            throw BizException.badRequest("品类编码或商品搜索关键词过长");
        }
        return imageLinks.attach(catalog.publishedProducts(new ProductSearch(categoryCode, keyword, sort, page, size)));
    }

    @Operation(operationId = "catalogShopGetProduct", summary = "查看商城商品详情",
            description = "按在售商品编号返回公开图文和当前售卖规格。")
    @GetMapping("/products/{saleProductNo}")
    MiniProductDetail product(@PathVariable String saleProductNo) {
        if (saleProductNo.length() > 40) {
            throw BizException.notFound("在售商品不存在或当前不可见");
        }
        return imageLinks.attach(catalog.publishedProduct(saleProductNo));
    }
}
