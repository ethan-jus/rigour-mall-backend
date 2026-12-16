package com.rigour.mall.usecase.catalog;

import com.rigour.mall.catalog.api.dto.Image;
import com.rigour.mall.catalog.api.dto.Listing;
import com.rigour.mall.catalog.api.dto.ListingPage;
import com.rigour.mall.catalog.api.dto.Product;
import com.rigour.mall.catalog.api.dto.Offer;
import com.rigour.mall.catalog.api.dto.MiniProductDetail;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.integration.cos.CosObjectStorage;
import com.rigour.mall.usecase.dictionary.ProductUnitLabels;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import java.util.Objects;
import org.springframework.stereotype.Service;

/** 读取时按当前域名及公桶前缀重新解析对象键，避免返回历史域名或不可信链接。 */
@Service
public final class ListingImageLinks {
    private final CosObjectStorage storage;

    private final SystemDictionaries dictionaries;

    public ListingImageLinks(CosObjectStorage storage, SystemDictionaries dictionaries) {
        this.dictionaries = dictionaries;
        this.storage = storage;
    }

    /** 按原始对象键生成链接，公桶未配置或键无效时返回 null。 */
    public String previewUrl(String key) {
        return storage.publicImageUrl(key).orElse(null);
    }

    public ListingPage attach(ListingPage result) {
        return new ListingPage(result.items().stream().map(this::attach).toList(), result.total(),
                result.page(), result.size(), result.stats());
    }

    public Listing attach(Listing listing) {
        return new Listing(
                listing.saleProductNo(), listing.productCode(), listing.skuCode(), listing.productName(),
                listing.categoryCode(), listing.categoryName(), listing.spec(), listing.baseUnit(),
                listing.baseSalePrice(), listing.saleUnitMode(), listing.boxQty(), listing.casePackQty(), listing.defaultPackQty(),
                listing.minSaleQty(),
                listing.status(), listing.description(), attach(listing.coverImage()),
                listing.images().stream().map(this::attach).toList(), listing.version(),
                listing.firstPublishedAt(), listing.publishedAt(), listing.offShelfAt(), listing.allowedActions());
    }

    public PageResponse<Product> attach(PageResponse<Product> result) {
        if (result.items().isEmpty()) return result;
        var units = dictionaries.productUnits();
        return PageResponse.of(result.items().stream().map(product -> attach(product, units)).toList(), result.total(),
                result.page(), result.size());
    }

    public MiniProductDetail attach(MiniProductDetail product) {
        var units = dictionaries.productUnits();
        return new MiniProductDetail(
                product.saleProductNo(), product.productCode(), product.name(), product.categoryCode(),
                product.categoryName(), product.priceFrom(), product.description(),
                product.images().stream().map(this::publicImage).filter(Objects::nonNull).toList(),
                product.offers().stream().map(offer -> display(offer, units)).toList(), product.buyable());
    }

    private static Offer display(Offer offer, ProductUnitLabels units) {
        return offer == null ? null : new Offer(offer.offerId(), offer.skuCode(), offer.spec(), units.base(offer.baseUnit()),
                offer.saleUnitMode(), offer.packQty(), offer.minSaleQty(), offer.listPrice(), offer.catalogVersion(), offer.buyable());
    }

    private Product attach(Product product, ProductUnitLabels units) {
        return new Product(product.saleProductNo(), product.productCode(), product.name(),
                product.categoryCode(), product.categoryName(), product.priceFrom(), publicImage(product.coverImage()),
                product.buyable(), display(product.defaultOffer(), units));
    }

    // 历史图片不符合当前公桶目录时，商城端连同对象键一起隐藏，后台仍可定位并替换旧图。
    private Image publicImage(Image image) {
        Image resolved = attach(image);
        return resolved == null || resolved.url() == null ? null : resolved;
    }

    private Image attach(Image image) {
        if (image == null) {
            return null;
        }
        return new Image(image.file_key(), previewUrl(image.file_key()), image.sortOrder());
    }
}
