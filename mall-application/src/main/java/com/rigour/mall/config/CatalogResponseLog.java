package com.rigour.mall.config;

import com.rigour.mall.catalog.api.dto.Category;
import com.rigour.mall.catalog.api.dto.Listing;
import com.rigour.mall.catalog.api.dto.ListingPage;
import com.rigour.mall.catalog.api.dto.Product;
import com.rigour.mall.catalog.api.dto.MiniProductDetail;
import com.rigour.mall.catalog.api.dto.Saved;
import com.rigour.mall.catalog.api.dto.SkuOption;
import com.rigour.mall.catalog.api.dto.StatusChange;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.usecase.catalog.ListingSupplierOption;
import com.rigour.mall.web.admin.catalog.dto.CatalogListingImageUploadResponse;
import com.rigour.mall.web.admin.catalog.dto.CatalogListingImportResponse;
import com.rigour.mall.web.admin.catalog.dto.CatalogListingPageResponse;
import com.rigour.mall.web.admin.catalog.dto.CatalogListingResponse;
import com.rigour.mall.web.admin.catalog.dto.CatalogSkuOptionResponse;
import com.rigour.mall.web.admin.catalog.dto.CategoryOption;
import com.rigour.mall.web.admin.catalog.dto.CategoryOptions;
import com.rigour.mall.web.admin.catalog.dto.ListingSupplierOptions;
import com.rigour.mall.web.admin.catalog.dto.SaleableProductResponse;
import com.rigour.mall.web.admin.catalog.dto.SaleableSkuResponse;
import com.rigour.mall.web.admin.promotions.dto.PromotionPageResponse;
import com.rigour.mall.web.admin.promotions.dto.PromotionRuleResponse;
import com.rigour.mall.web.admin.promotions.dto.PromotionSavedResponse;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

@RestControllerAdvice(basePackages = {
    "com.rigour.mall.web.admin.catalog",
    "com.rigour.mall.web.admin.promotions",
    "com.rigour.mall.web.mini.catalog"
})
class CatalogResponseLog implements ResponseBodyAdvice<Object> {
    private static final int MAX_ITEM_SAMPLES = 5;

    @Override
    public boolean supports(MethodParameter method, Class<? extends HttpMessageConverter<?>> converterType) {
        return true;
    }

    @Override
    public Object beforeBodyWrite(
            Object body, MethodParameter method, MediaType contentType,
            Class<? extends HttpMessageConverter<?>> converterType,
            ServerHttpRequest request, ServerHttpResponse response) {
        if (request instanceof ServletServerHttpRequest servletRequest) {
            servletRequest.getServletRequest().setAttribute(CatalogRequestLogFilter.RESULT_DETAILS, summary(body));
        }
        return body;
    }

    private static Map<String, Object> summary(Object body) {
        var details = new LinkedHashMap<String, Object>(identifiers(body));
        switch (body) {
            case ListingPage data -> appendPage(details, data.items(), data.total());
            case CatalogListingPageResponse data -> appendPage(details, data.items(), data.total());
            case CatalogListingResponse data -> {
                details.putAll(summary(data.listing()));
                details.put("publishingStatus", data.publishingStatus());
                CatalogRequestLogFilter.putBusinessCode(details, "supplierCode", data.supplierCode());
            }
            case CatalogListingImportResponse data -> {
                details.put("createdCount", data.createdCount());
                details.put("updatedCount", data.updatedCount());
                details.put("skippedCount", data.skippedCount());
                details.put("failedCount", data.failedCount());
                details.put("failedRowSamples", data.errors().stream().limit(MAX_ITEM_SAMPLES)
                        .map(error -> error.rowNumber()).toList());
            }
            case byte[] data -> details.put("sizeBytes", data.length);
            case PromotionPageResponse data -> {
                appendPage(details, data.items(), data.total());
                details.put("activeCount", data.activeCount());
                if (data.defaultPromotion() != null) {
                    details.put("defaultPromotion", summary(data.defaultPromotion()));
                }
            }
            case PromotionSavedResponse data -> details.put("version", data.version());
            case PromotionRuleResponse data -> {
                details.put("status", data.status());
                details.put("ruleType", data.ruleType());
                details.put("version", data.version());
            }
            case CategoryOptions data -> appendItems(details, data.items());
            case ListingSupplierOptions data -> appendItems(details, data.items());
            case PageResponse<?> data -> appendPage(details, data.items(), data.total());
            case List<?> data -> appendItems(details, data);
            case Listing data -> {
                details.put("status", data.status());
                details.put("version", data.version());
                details.put("boxQty", data.boxQty());
                details.put("casePackQty", data.casePackQty());
                details.put("imageCount", data.images().size());
            }
            case Saved data -> details.put("version", data.version());
            case StatusChange data -> {
                details.put("status", data.status());
                details.put("version", data.version());
            }
            case MiniProductDetail data -> {
                details.put("buyable", data.buyable());
                details.put("imageCount", data.images().size());
                details.put("offerCount", data.offers().size());
            }
            case ProblemDetail data -> details.put("status", data.getStatus());
            case null, default -> {}
        }
        return details;
    }

    private static void appendPage(Map<String, Object> details, List<?> items, long total) {
        appendItems(details, items);
        details.put("total", total);
    }

    private static void appendItems(Map<String, Object> details, List<?> items) {
        details.put("itemCount", items.size());
        if (!items.isEmpty() && items.getFirst() instanceof CatalogListingImageUploadResponse) {
            long totalSize = items.stream().map(CatalogListingImageUploadResponse.class::cast)
                    .mapToLong(CatalogListingImageUploadResponse::sizeBytes).sum();
            details.put("fileCount", items.size());
            details.put("sizeBytes", totalSize);
            return;
        }
        if (!items.isEmpty() && items.getFirst() instanceof SaleableProductResponse) {
            int skuCount = 0;
            long listedCount = 0;
            for (Object item : items) {
                var skus = ((SaleableProductResponse) item).skus();
                skuCount += skus.size();
                listedCount += skus.stream().filter(SaleableSkuResponse::alreadyListed).count();
            }
            details.put("skuCount", skuCount);
            details.put("alreadyListedCount", listedCount);
        }
        // 只记录少量业务编号样本，避免大列表产生大段日志。
        if (!items.isEmpty()) {
            details.put("itemSamples", items.stream().limit(MAX_ITEM_SAMPLES).map(CatalogResponseLog::identifiers)
                    .filter(item -> !item.isEmpty()).toList());
        }
    }

    private static Map<String, Object> identifiers(Object body) {
        var details = new LinkedHashMap<String, Object>();
        switch (body) {
            case Listing data -> listingCodes(details, data.saleProductNo(), data.productCode(), data.skuCode());
            case CatalogListingResponse data -> details.putAll(identifiers(data.listing()));
            case ListingSupplierOption data ->
                CatalogRequestLogFilter.putBusinessCode(details, "supplierCode", data.supplierCode());
            case Saved data -> CatalogRequestLogFilter.putSaleProductNo(details, data.saleProductNo());
            case StatusChange data -> CatalogRequestLogFilter.putSaleProductNo(details, data.saleProductNo());
            case Product data -> listingCodes(
                    details, data.saleProductNo(), data.productCode(), data.defaultOffer().skuCode());
            case MiniProductDetail data -> {
                String skuCode = data.offers().isEmpty() ? null : data.offers().getFirst().skuCode();
                listingCodes(details, data.saleProductNo(), data.productCode(), skuCode);
            }
            case SaleableProductResponse data -> listingCodes(details, null, data.productCode(),
                    data.skus().isEmpty() ? null : data.skus().getFirst().skuCode());
            case SkuOption data -> listingCodes(details, null, data.productCode(), data.skuCode());
            case CatalogSkuOptionResponse data -> details.putAll(identifiers(data.sku()));
            case Category data -> CatalogRequestLogFilter.putBusinessCode(details, "categoryCode", data.categoryCode());
            case CategoryOption data ->
                CatalogRequestLogFilter.putBusinessCode(details, "categoryCode", data.categoryCode());
            case PromotionSavedResponse data ->
                CatalogRequestLogFilter.putBusinessCode(details, "ruleNo", data.ruleNo());
            case PromotionRuleResponse data ->
                CatalogRequestLogFilter.putBusinessCode(details, "ruleNo", data.ruleNo());
            case null, default -> {}
        }
        return details;
    }

    private static void listingCodes(Map<String, Object> details, String saleProductNo, String productCode,
                                     String skuCode) {
        CatalogRequestLogFilter.putSaleProductNo(details, saleProductNo);
        CatalogRequestLogFilter.putBusinessCode(details, "productCode", productCode);
        CatalogRequestLogFilter.putBusinessCode(details, "skuCode", skuCode);
    }
}
