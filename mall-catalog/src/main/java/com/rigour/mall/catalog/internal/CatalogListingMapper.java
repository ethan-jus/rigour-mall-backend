package com.rigour.mall.catalog.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.rigour.mall.catalog.api.ListingCatalog.HotCard;
import com.rigour.mall.catalog.api.ListingCatalog.PublishedListing;
import com.rigour.mall.catalog.api.dto.Category;
import com.rigour.mall.catalog.api.dto.Filters;
import com.rigour.mall.catalog.api.dto.ProductSearch;
import com.rigour.mall.catalog.api.dto.Stats;
import com.rigour.mall.catalog.api.enums.ListingStatus;
import com.rigour.mall.catalog.api.enums.SaleUnitMode;
import com.rigour.mall.catalog.internal.model.ImageRow;
import com.rigour.mall.catalog.internal.model.ImportRequestRow;
import com.rigour.mall.catalog.internal.model.ListingInsert;
import com.rigour.mall.catalog.internal.model.ListingNumberAliases;
import com.rigour.mall.catalog.internal.model.ListingImportSkuRow;
import com.rigour.mall.catalog.internal.model.ListingRow;
import com.rigour.mall.catalog.internal.model.RequestRow;
import com.rigour.mall.catalog.internal.model.SkuRow;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface CatalogListingMapper extends BaseMapper<ListingInsert> {
    boolean minimumFitsPack(@Param("skuCode") String skuCode, @Param("packQty") int packQty);

    String overflowingPromotion(@Param("skuCode") String skuCode, @Param("packQty") int packQty);

    List<ListingRow> list(@Param("filters") Filters filters, @Param("offset") long offset);

    long count(@Param("filters") Filters filters);

    Stats stats();

    ListingRow detail(@Param("saleProductNo") String saleProductNo);

    ListingRow lockListing(@Param("saleProductNo") String saleProductNo);

    ListingNumberAliases numberAliases(@Param("saleProductNo") String saleProductNo);

    ListingRow listingBySku(@Param("skuCode") String skuCode);

    int deleteDraft(@Param("id") long id, @Param("version") long version, @Param("staffId") long staffId);

    List<ListingImportSkuRow> importSkuCodes(@Param("productReferences") List<String> productReferences);

    SkuRow lockAvailableSku(@Param("productCode") String productCode, @Param("skuCode") String skuCode,
                            @Param("requirePublished") boolean requirePublished);

    int updateImportedFields(@Param("saleProductNo") String saleProductNo, @Param("version") long version,
                             @Param("saleUnit") SaleUnitMode saleUnit, @Param("casePackQty") int casePackQty,
                             @Param("status") ListingStatus status, @Param("staffId") long staffId);

    int updateContent(@Param("id") long id, @Param("version") long version, @Param("saleUnit") SaleUnitMode saleUnit,
                      @Param("boxQty") int boxQty, @Param("casePackQty") int casePackQty,
                      @Param("description") String description, @Param("replacement") SkuRow replacement,
                      @Param("status") ListingStatus status,
                      @Param("staffId") long staffId);

    int updateStatus(@Param("id") long id, @Param("version") long version, @Param("status") ListingStatus status,
                     @Param("staffId") long staffId);

    void retireImages(@Param("saleProductNo") String saleProductNo, @Param("staffId") long staffId);

    int insertImages(@Param("images") List<ImageRow> images);

    List<ImageRow> images(@Param("listingNumbers") List<String> listingNumbers);

    List<SkuRow> skuOptions(@Param("keyword") String keyword, @Param("saleProductNo") String saleProductNo,
                            @Param("includeBoundSkus") boolean includeBoundSkus,
                            @Param("offset") long offset, @Param("size") int size);

    long countSkuOptions(@Param("keyword") String keyword, @Param("saleProductNo") String saleProductNo,
                         @Param("includeBoundSkus") boolean includeBoundSkus);

    List<Category> categoryOptions(@Param("enabledOnly") boolean enabledOnly);

    List<Category> publishedCategories();

    List<PublishedListing> buyableListings(@Param("numbers") List<String> numbers);

    List<HotCard> buyableCards();

    String productCode(@Param("saleProductNo") String saleProductNo);

    List<PublishedListing> buyableOptions(@Param("category") String category, @Param("term") String term,
                                          @Param("offset") long offset, @Param("size") int size);

    long countBuyableOptions(@Param("category") String category, @Param("term") String term);

    List<ListingRow> publishedProducts(@Param("search") ProductSearch search, @Param("offset") long offset,
                                       @Param("stockOrder") List<String> stockOrder);

    long countPublishedProducts(@Param("search") ProductSearch search);

    ListingRow publishedProduct(@Param("saleProductNo") String saleProductNo);

    void claimRequest(@Param("id") long id, @Param("actorId") long actorId, @Param("action") String action,
                      @Param("requestKey") String requestKey, @Param("requestHash") String requestHash);

    RequestRow readRequest(@Param("actorId") long actorId, @Param("action") String action,
                           @Param("requestKey") String requestKey);

    ImportRequestRow readImportRequest(@Param("actorId") long actorId, @Param("requestKey") String requestKey);

    int completeImportRequest(@Param("actorId") long actorId, @Param("requestKey") String requestKey,
                              @Param("resultJson") String resultJson);

    void completeRequest(@Param("actorId") long actorId, @Param("action") String action,
                         @Param("requestKey") String requestKey, @Param("saleProductNo") String saleProductNo,
                         @Param("resultVersion") long resultVersion, @Param("resultStatus") ListingStatus resultStatus,
                         @Param("changedAt") LocalDateTime changedAt);
}
