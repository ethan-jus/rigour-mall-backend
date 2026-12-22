package com.rigour.mall.catalog.internal;

import com.rigour.mall.catalog.api.SaleError;
import com.rigour.mall.catalog.api.CatalogOrderReferences;
import com.rigour.mall.catalog.api.ListingCatalog;
import com.rigour.mall.catalog.api.ListingCatalog.HotCard;
import com.rigour.mall.catalog.api.dto.Actions;
import com.rigour.mall.catalog.api.dto.Category;
import com.rigour.mall.catalog.api.dto.Edit;
import com.rigour.mall.catalog.api.dto.Filters;
import com.rigour.mall.catalog.api.dto.Image;
import com.rigour.mall.catalog.api.dto.Listing;
import com.rigour.mall.catalog.api.dto.ListingImportDraft;
import com.rigour.mall.catalog.api.dto.ListingImportPatch;
import com.rigour.mall.catalog.api.dto.ListingImportSkuResolution;
import com.rigour.mall.catalog.api.dto.ListingPage;
import com.rigour.mall.catalog.api.dto.MiniProductDetail;
import com.rigour.mall.catalog.api.dto.Mutation;
import com.rigour.mall.catalog.api.dto.Offer;
import com.rigour.mall.catalog.api.dto.Product;
import com.rigour.mall.catalog.api.dto.ProductSearch;
import com.rigour.mall.catalog.api.dto.Saved;
import com.rigour.mall.catalog.api.dto.SkuOption;
import com.rigour.mall.catalog.api.dto.StatusChange;
import com.rigour.mall.catalog.api.enums.ListingAction;
import com.rigour.mall.catalog.api.enums.ListingDuplicateStrategy;
import com.rigour.mall.catalog.api.enums.ListingImportMode;
import com.rigour.mall.catalog.api.enums.ListingImportRowAction;
import com.rigour.mall.catalog.api.enums.ListingStatus;
import com.rigour.mall.catalog.api.enums.SaleUnitMode;
import com.rigour.mall.catalog.internal.model.ImageRow;
import com.rigour.mall.catalog.internal.model.ImportRequestRow;
import com.rigour.mall.catalog.internal.model.ListingInsert;
import com.rigour.mall.catalog.internal.model.ListingRow;
import com.rigour.mall.catalog.internal.model.RequestRow;
import com.rigour.mall.catalog.internal.model.SkuRow;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.foundation.PublicImageUrls;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class CatalogListingService implements ListingCatalog {
    private static final String MINI_PROGRAM = "MINI_PROGRAM";
    private static final Pattern REQUEST_KEY = Pattern.compile("[A-Za-z0-9._:-]{1,128}");
    private static final Pattern FILE_KEY = Pattern.compile("[\\p{L}\\p{N}_-][\\p{L}\\p{N}._/-]{0,511}");

    private final CatalogListingMapper mapper;
    private final PublicImageUrls imageUrls;
    private final IdGenerator idGenerator;
    private final CatalogOrderReferences references;

    CatalogListingService(CatalogListingMapper mapper, IdGenerator idGenerator,
                          PublicImageUrls imageUrls, CatalogOrderReferences references) {
        this.references = references;
        this.mapper = mapper;
        this.imageUrls = imageUrls;
        this.idGenerator = idGenerator;
    }

    @Override
    @Transactional(readOnly = true)
    public ListingPage list(Filters filters, Actions actions) {
        var query = new Filters(clean(filters.productName()), clean(filters.categoryCode()), filters.status(),
                clean(filters.supplierCode()), filters.supplierMissing(), filters.page(), filters.size());
        List<ListingRow> rows = mapper.list(query, offset(query.page(), query.size()));
        Map<String, List<ImageRow>> images = imagesFor(rows);
        var usage = draftUsage(rows, actions);
        List<Listing> listings = rows.stream()
                .map(row -> listingView(row, images.getOrDefault(row.saleProductNo(), List.of()), actions, usage))
                .toList();
        return new ListingPage(listings, mapper.count(query), query.page(), query.size(), mapper.stats());
    }

    @Override
    @Transactional(readOnly = true)
    public Listing detail(String saleProductNo, Actions actions) {
        ListingRow row = requireListing(mapper.detail(saleProductNo));
        return listingView(row, mapper.images(List.of(row.saleProductNo())), actions,
                draftUsage(List.of(row), actions));
    }

    @Override
    @Transactional
    public Mutation<Saved> create(long staffId, Edit input, String requestKey) {
        Edit edit = normalize(input);
        ListingStatus target = edit.status() == null ? ListingStatus.PENDING : edit.status();
        if (target == ListingStatus.OFF_SHELF) {
            throw SaleError.LISTING_CREATE_STATUS_INVALID.field("status");
        }
        RequestRow request = reserve(staffId, "CREATE", requestKey, digest(
                body(edit, Objects.toString(target), edit.productCode(), edit.skuCode())));
        if (request.saleProductNo() != null) {
            return saved(request);
        }

        SkuRow sku = requireSku(edit.productCode(), edit.skuCode(), target == ListingStatus.ON_SALE);
        ListingRow row = createListing(staffId, edit, sku, target);
        complete(staffId, "CREATE", requestKey, row);
        return new Mutation<>(new Saved(row.saleProductNo(), row.version()), false);
    }

    private ListingRow createListing(long staffId, Edit edit, SkuRow sku, ListingStatus target) {
        checkPack(sku.skuCode(), null, target, edit.saleUnitMode(),
                casePackQty(edit, sku.defaultPackQty()), sku.defaultPackQty());
        long id = idGenerator.nextId();
        Instant createdAt = Instant.now();
        String saleProductNo = CatalogBusinessCode.LISTING.format(id);
        LocalDateTime publishedAt = target == ListingStatus.ON_SALE
                ? LocalDateTime.ofInstant(createdAt, ZoneOffset.UTC) : null;
        try {
            var listing = new ListingInsert(id, saleProductNo, MINI_PROGRAM,
                    sku.productCode(), sku.skuCode(), sku.productName(), sku.baseSalePrice(), target,
                    edit.saleUnitMode(), edit.boxQty(), casePackQty(edit, sku.defaultPackQty()), edit.description(),
                    publishedAt, publishedAt, staffId, staffId);
            if (mapper.insert(listing) != 1) {
                throw new IllegalStateException("在售商品主记录未写入");
            }
        } catch (DuplicateKeyException duplicate) {
            throw SaleError.LISTING_SKU_DUPLICATE.exception();
        }
        replaceImages(saleProductNo, staffId, edit.imageFileKeys());
        return requireListing(mapper.detail(saleProductNo));
    }

    @Override
    @Transactional
    public Mutation<Saved> update(long staffId, String saleProductNo, long version, Edit input, boolean mayChangeStatus,
                                  String requestKey, Consumer<String> verifyNewImageKey) {
        Edit edit = normalize(input, true);
        RequestRow request = reserveForNumber(staffId, "UPDATE", requestKey, saleProductNo,
                number -> digest(body(edit, number, Long.toString(version), edit.productCode(),
                        edit.skuCode(), Objects.toString(edit.status(), ""))));
        if (request.saleProductNo() != null) {
            return saved(request);
        }
        ListingRow row = requireVersion(saleProductNo, version);
        ListingStatus target = edit.status() != row.status() ? edit.status() : null;
        if (target != null && !mayChangeStatus) {
            throw SaleError.LISTING_STATUS_FORBIDDEN.exception();
        }
        SkuRow replacement = replacementSku(row, edit, target);
        if (target != null && replacement == null) {
            checkTransition(row, target, true);
        }
        var currentImageKeys = mapper.images(List.of(row.saleProductNo())).stream()
                .map(ImageRow::fileKey).collect(Collectors.toSet());
        if (edit.imageFileKeys().isEmpty()) {
            validateEmptyImages(row, target, !currentImageKeys.isEmpty());
        }
        // 换规格或发布须核对最终图集，普通编辑保留既有图片时不依赖上传服务。
        edit.imageFileKeys().stream()
                .filter(key -> replacement != null || target == ListingStatus.ON_SALE || !currentImageKeys.contains(key))
                .forEach(verifyNewImageKey);
        row = updateListing(staffId, row, edit, target, replacement);
        complete(staffId, "UPDATE", requestKey, row);
        return new Mutation<>(new Saved(row.saleProductNo(), row.version()), false);
    }

    // 页面和导入均只允许未发布过的无图草稿继续留空，防止覆盖时清空原图或绕过发布校验。
    private static void validateEmptyImages(ListingRow row, ListingStatus target, boolean hasImages) {
        boolean emptyDraft = row.status() == ListingStatus.PENDING && row.firstPublishedAt() == null && target == null;
        boolean stopping = row.status() == ListingStatus.ON_SALE && target == ListingStatus.OFF_SHELF;
        if (hasImages || !(emptyDraft || stopping)) {
            throw SaleError.LISTING_IMAGE_REQUIRED.field("imageFileKeys");
        }
    }

    /** 已持有货架行锁。只校验新目标的有效性，失效主档上的未发布草稿也可重新选品。 */
    private SkuRow replacementSku(ListingRow row, Edit edit, ListingStatus target) {
        if (!changesSku(row, edit)) {
            return null;
        }
        if (edit.productCode() == null || edit.skuCode() == null) {
            throw SaleError.LISTING_PRODUCT_REQUIRED.exception();
        }
        var numbers = List.of(row.saleProductNo());
        if (!neverPublished(row) || !references.orderedListings(numbers).isEmpty()
                || !references.linkedListings(numbers).isEmpty()) {
            throw SaleError.LISTING_SKU_IMMUTABLE.exception();
        }
        if (target != null && target != ListingStatus.ON_SALE) {
            throw SaleError.LISTING_OFF_SALE_INVALID.exception();
        }
        // 拒绝两条草稿互换时交叉等待对方 SKU 锁，并发抢占另由渠道唯一键兜底。
        if (!row.skuCode().equals(edit.skuCode()) && mapper.listingBySku(edit.skuCode()) != null) {
            throw SaleError.LISTING_SKU_DUPLICATE.exception();
        }
        return requireSku(edit.productCode(), edit.skuCode(), target == ListingStatus.ON_SALE);
    }

    private static boolean changesSku(ListingRow row, Edit edit) {
        return (edit.productCode() != null && !edit.productCode().equals(row.productCode()))
                || (edit.skuCode() != null && !edit.skuCode().equals(row.skuCode()));
    }

    private ListingRow updateListing(long staffId, ListingRow row, Edit edit, ListingStatus target, SkuRow replacement) {
        // 导入覆盖不换规格。匹配后若被并发改绑，必须拒绝旧模板。
        if (replacement == null && changesSku(row, edit)) {
            throw changed();
        }
        if (replacement == null && target == null) {
            requireSku(row.productCode(), row.skuCode(), row.status() == ListingStatus.ON_SALE);
        }
        int masterPack = replacement == null ? row.defaultPackQty() : replacement.defaultPackQty();
        int casePack = casePackQty(edit, replacement == null ? row.casePackQty() : masterPack);
        checkPack(replacement == null ? row.skuCode() : replacement.skuCode(), row.status(),
                target == null ? row.status() : target, edit.saleUnitMode(), casePack, masterPack);
        try {
            if (mapper.updateContent(row.id(), row.version(), edit.saleUnitMode(), edit.boxQty(),
                    casePack, edit.description(), replacement, target, staffId) != 1) {
                throw changed();
            }
        } catch (DuplicateKeyException duplicate) {
            throw SaleError.LISTING_SKU_DUPLICATE.exception();
        }
        replaceImages(row.saleProductNo(), staffId, edit.imageFileKeys());
        return requireListing(mapper.detail(row.saleProductNo()));
    }

    @Override
    @Transactional
    public Mutation<StatusChange> changeStatus(
            long staffId, String saleProductNo, long version, ListingStatus target, Actions actions, String requestKey) {
        RequestRow request = reserveForNumber(staffId, "STATUS", requestKey, saleProductNo,
                number -> digest(List.of(number, Long.toString(version), target.name())));
        if (request.saleProductNo() != null) {
            return new Mutation<>(new StatusChange(request.saleProductNo(), request.resultStatus(),
                    request.resultVersion(), allowedActions(request.resultStatus(), actions, false, false),
                    instant(request.changedAt())), true);
        }

        ListingRow row = requireVersion(saleProductNo, version);
        if (row.status() != target) {
            checkTransition(row, target, false);
            checkPack(row.skuCode(), row.status(), target, row.saleUnitMode(), row.casePackQty(), row.defaultPackQty());
            if (mapper.updateStatus(row.id(), version, target, staffId) != 1) {
                throw changed();
            }
            row = requireListing(mapper.detail(saleProductNo));
        }
        complete(staffId, "STATUS", requestKey, row);
        return new Mutation<>(new StatusChange(row.saleProductNo(), row.status(), row.version(),
                allowedActions(row.status(), actions, false, false), instant(row.updatedAt())), false);
    }

    @Override
    @Transactional
    public Mutation<Saved> delete(long staffId, String saleProductNo, long version, String requestKey) {
        if (version < 1) {
            throw SaleError.LISTING_DELETE_VERSION_INVALID.field("version");
        }
        RequestRow request = reserveForNumber(staffId, "DELETE", requestKey, saleProductNo,
                number -> digest(List.of(number, Long.toString(version))));
        if (request.saleProductNo() != null) {
            return saved(request);
        }

        ListingRow row = requireVersion(saleProductNo, version);
        if (!deletable(row)) {
            throw SaleError.LISTING_NOT_DELETABLE.exception();
        }
        if (!references.orderedListings(List.of(row.saleProductNo())).isEmpty()) {
            throw SaleError.LISTING_ORDER_REFERENCED.exception();
        }
        if (mapper.deleteDraft(row.id(), version, staffId) != 1) {
            throw changed();
        }
        mapper.retireImages(row.saleProductNo(), staffId);
        long deletedVersion = version + 1;
        mapper.completeRequest(staffId, "DELETE", requestKey, row.saleProductNo(), deletedVersion,
                row.status(), row.updatedAt());
        return new Mutation<>(new Saved(row.saleProductNo(), deletedVersion), false);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public String reserveImport(long staffId, String requestKey, String requestHash) {
        validateRequestKey(requestKey);
        mapper.claimRequest(idGenerator.nextId(), staffId, "IMPORT", requestKey, requestHash);
        ImportRequestRow existing = mapper.readImportRequest(staffId, requestKey);
        if (existing == null || !requestHash.equals(existing.requestHash())) {
            throw SaleError.LISTING_IMPORT_KEY_REUSED.exception();
        }
        return existing.resultJson();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void completeImport(long staffId, String requestKey, String resultJson) {
        if (mapper.completeImportRequest(staffId, requestKey, resultJson) != 1) {
            throw SaleError.LISTING_IMPORT_RESULT_SAVED.exception();
        }
    }

    @Override
    @Transactional(propagation = Propagation.NESTED)
    public ListingImportRowAction importRow(long staffId, ListingImportDraft draft, ListingImportMode mode,
                                            ListingDuplicateStrategy duplicateStrategy, boolean publishAllowed) {
        String skuCode = clean(draft.skuCode());
        if (skuCode == null) {
            throw SaleError.LISTING_SKU_REQUIRED.field("skuCode");
        }
        ListingRow existing = mapper.listingBySku(skuCode);
        if (existing != null && (mode == ListingImportMode.CREATE_ONLY
                || duplicateStrategy == ListingDuplicateStrategy.SKIP)) {
            return ListingImportRowAction.SKIPPED;
        }
        if (existing == null && draft.version() != null) {
            throw SaleError.LISTING_IMPORT_TARGET_MISSING.exception();
        }
        Edit edit = normalize(new Edit(null, draft.skuCode(), draft.saleUnitMode(), draft.boxQty(),
                draft.casePackQty(), draft.status(), draft.description(), draft.imageFileKeys()), existing != null);
        if (existing != null) {
            if (draft.version() == null || draft.version() < 1) {
                throw SaleError.LISTING_IMPORT_VERSION_REQUIRED.exception();
            }
            ListingRow locked = requireVersion(existing.saleProductNo(), draft.version());
            if (edit.status() != null && edit.status() != locked.status()) {
                throw SaleError.LISTING_IMPORT_STATUS_IMMUTABLE.exception();
            }
            if (edit.imageFileKeys().isEmpty()) {
                validateEmptyImages(locked, null, !mapper.images(List.of(locked.saleProductNo())).isEmpty());
            }
            updateListing(staffId, locked,
                    new Edit(null, existing.skuCode(), edit.saleUnitMode(), edit.boxQty(), edit.casePackQty(), edit.status(),
                            edit.description(), edit.imageFileKeys()), null, null);
            return ListingImportRowAction.UPDATED;
        }

        ListingStatus target = edit.status() == null ? ListingStatus.PENDING : edit.status();
        if (target == ListingStatus.OFF_SHELF) {
            throw SaleError.LISTING_CREATE_STATUS_INVALID.field("status");
        }
        if (target == ListingStatus.ON_SALE && !publishAllowed) {
            throw SaleError.LISTING_PUBLISH_FORBIDDEN.exception();
        }
        SkuRow sku = mapper.lockAvailableSku(null, edit.skuCode(), target == ListingStatus.ON_SALE);
        if (sku == null) {
            throw target == ListingStatus.ON_SALE
                    ? SaleError.LISTING_IMPORT_PUBLISH_SKU_UNAVAILABLE.exception()
                    : SaleError.LISTING_IMPORT_SKU_UNAVAILABLE.exception();
        }
        createListing(staffId, edit, sku, target);
        return ListingImportRowAction.CREATED;
    }

    @Override
    public Map<String, ListingImportSkuResolution> resolveImportSkus(List<String> productReferences) {
        if (productReferences.isEmpty()) {
            return Map.of();
        }
        var result = new HashMap<String, ListingImportSkuResolution>();
        for (var row : mapper.importSkuCodes(productReferences)) {
            String reference = productReferences.get(row.inputOrdinal() - 1);
            boolean ambiguous = row.candidateCount() > 1;
            result.put(reference, new ListingImportSkuResolution(ambiguous ? null : row.skuCode(), ambiguous,
                    row.saleProductNo(), row.version()));
        }
        return Map.copyOf(result);
    }

    @Override
    @Transactional(propagation = Propagation.NESTED)
    public ListingImportRowAction importPrototypeRow(long staffId, ListingImportSkuResolution match,
                                                      ListingImportPatch patch, Actions actions) {
        if (match == null || match.ambiguous() || clean(match.skuCode()) == null) {
            throw SaleError.LISTING_IMPORT_SKU_AMBIGUOUS.exception();
        }
        if (match.saleProductNo() == null) {
            // 十列模板不提供图文，新建只生成待发布草稿。并发首次新增由渠道和 SKU 的唯一约束拦截。
            if (patch.targetStatus(ListingStatus.PENDING) != ListingStatus.PENDING) {
                throw SaleError.LISTING_IMPORT_DRAFT_ONLY.exception();
            }
            SkuRow sku = mapper.lockAvailableSku(null, match.skuCode(), false);
            if (sku == null) {
                throw SaleError.LISTING_IMPORT_SKU_DISABLED.exception();
            }
            SaleUnitMode mode = patch.saleUnitMode() == null ? SaleUnitMode.SINGLE : patch.saleUnitMode();
            int boxQty = mode == SaleUnitMode.CASE ? Math.max(1, sku.defaultPackQty()) : 1;
            var draft = new Edit(sku.productCode(), sku.skuCode(), mode, boxQty, null,
                    ListingStatus.PENDING, "", List.of());
            createListing(staffId, draft, sku, ListingStatus.PENDING);
            return ListingImportRowAction.CREATED;
        }
        if (!actions.edit()) {
            throw SaleError.LISTING_EDIT_FORBIDDEN.exception();
        }
        // 十列没有客户端版本。以批量解析时读到的业务编号和版本为准，拒绝期间的编辑、删除和同 SKU 重建。
        if (match.version() == null || match.version() < 1) {
            throw changed();
        }
        ListingRow row = requireVersion(match.saleProductNo(), match.version());
        if (!match.skuCode().equals(row.skuCode())) {
            throw changed();
        }
        ListingStatus target = patch.targetStatus(row.status());
        boolean changeStatus = target != row.status();
        boolean changeUnit = patch.saleUnitMode() != null && patch.saleUnitMode() != row.saleUnitMode();
        if (!changeStatus && !changeUnit) {
            return ListingImportRowAction.SKIPPED;
        }
        if (changeStatus) {
            if (!actions.changeStatus()) {
                throw SaleError.LISTING_STATUS_FORBIDDEN.exception();
            }
            checkTransition(row, target, false);
        } else {
            // 批量解析只做预匹配，写入前锁定并复核选中规格，避免只改售卖单位绕过主档校验。
            requireSku(row.productCode(), row.skuCode(), row.status() == ListingStatus.ON_SALE);
        }
        // 不替换图集、描述或主档。切换售卖方式只调整换算量，实际箱规始终沿用当前货架。
        checkPack(row.skuCode(), row.status(), changeStatus ? target : row.status(),
                changeUnit ? patch.saleUnitMode() : row.saleUnitMode(), row.casePackQty(), row.defaultPackQty());
        if (mapper.updateImportedFields(row.saleProductNo(), row.version(), changeUnit ? patch.saleUnitMode() : null,
                row.casePackQty(), changeStatus ? target : null, staffId) != 1) {
            throw changed();
        }
        return ListingImportRowAction.UPDATED;
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<SkuOption> skuOptions(
            String keyword, String saleProductNo, boolean includeBoundSkus, int page, int size) {
        String normalized = clean(keyword);
        String current = clean(saleProductNo);
        List<SkuOption> rows = mapper.skuOptions(normalized, current, includeBoundSkus, offset(page, size), size).stream()
                .map(sku -> new SkuOption(sku.productCode(), sku.productName(), sku.skuCode(), sku.spec(),
                        sku.categoryCode(), sku.categoryName(), sku.baseUnit(), sku.baseSalePrice(),
                        sku.defaultPackQty(), sku.minSaleQty()))
                .toList();
        return PageResponse.of(rows, mapper.countSkuOptions(normalized, current, includeBoundSkus), page, size);
    }

    @Override
    public List<Category> categoryOptions(boolean enabledOnly) {
        return mapper.categoryOptions(enabledOnly);
    }

    @Override
    public List<PublishedListing> buyableListings(List<String> saleProductNos) {
        return saleProductNos.isEmpty() ? List.of() : mapper.buyableListings(saleProductNos);
    }

    @Override
    @Transactional(readOnly = true)
    public List<HotCard> buyableCards() {
        return mapper.buyableCards();
    }

    @Override
    @Transactional(readOnly = true)
    public String productCode(String saleProductNo) {
        return saleProductNo == null ? null : mapper.productCode(saleProductNo);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<PublishedListing> buyableOptions(String categoryCode, String keyword, int page, int size) {
        long start = offset(page, size);
        String term = clean(keyword);
        return PageResponse.of(mapper.buyableOptions(categoryCode, term, start, size),
                mapper.countBuyableOptions(categoryCode, term), page, size);
    }

    @Override
    public List<Category> publishedCategories() {
        return mapper.publishedCategories();
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<Product> publishedProducts(ProductSearch search, List<String> stockOrder) {
        var query = new ProductSearch(clean(search.categoryCode()), clean(search.keyword()), search.sort(),
                search.page(), search.size());
        List<ListingRow> rows = mapper.publishedProducts(query, offset(query.page(), query.size()), stockOrder);
        Map<String, List<ImageRow>> images = imagesFor(rows);
        List<Product> products = rows.stream().map(row -> {
            Offer offer = offer(row);
            return new Product(row.saleProductNo(), row.productCode(), row.productName(), row.categoryCode(),
                    row.categoryName(), offer.listPrice(), cover(images.getOrDefault(row.saleProductNo(), List.of())),
                    offer.buyable(), offer, null);
        }).toList();
        return PageResponse.of(products, mapper.countPublishedProducts(query), query.page(), query.size());
    }

    @Override
    @Transactional(readOnly = true)
    public MiniProductDetail publishedProduct(String saleProductNo) {
        ListingRow row = mapper.publishedProduct(saleProductNo);
        if (row == null) {
            throw SaleError.MINI_PRODUCT_UNAVAILABLE.exception();
        }
        Offer offer = offer(row);
        return new MiniProductDetail(row.saleProductNo(), row.productCode(), row.productName(), row.categoryCode(),
                row.categoryName(), offer.listPrice(), row.description(),
                mapper.images(List.of(row.saleProductNo())).stream().map(CatalogListingService::image).toList(),
                List.of(offer), offer.buyable(), null);
    }

    private void checkPack(String skuCode, ListingStatus previous, ListingStatus next,
                           SaleUnitMode unit, int casePack, int masterPack) {
        boolean withdrawing = previous == ListingStatus.ON_SALE && next != ListingStatus.ON_SALE;
        if (!withdrawing && !mapper.minimumFitsPack(skuCode, unit == SaleUnitMode.CASE ? casePack : 1)) {
            throw SaleError.LISTING_MINIMUM_UNSUPPORTED.exception();
        }
        if (next == ListingStatus.ON_SALE || withdrawing) {
            String rule = mapper.overflowingPromotion(skuCode, withdrawing ? masterPack : casePack);
            if (rule != null) {
                var reason = SaleError.LISTING_PROMOTION_OVERFLOW;
                throw reason.exception(reason.detail().formatted(rule));
            }
        }
    }

    private void checkTransition(ListingRow row, ListingStatus target, boolean replacingImages) {
        if (row.status() != ListingStatus.ON_SALE && target != ListingStatus.ON_SALE) {
            throw SaleError.LISTING_OFF_SALE_INVALID.exception();
        }
        if (target == ListingStatus.ON_SALE) {
            requireSku(row.productCode(), row.skuCode(), true);
            // 状态按钮和十列导入共用此路径。编辑发布则校验本次提交的最终图集，允许移除过期旧图。
            if (!replacingImages) {
                var images = mapper.images(List.of(row.saleProductNo()));
                if (clean(row.description()) == null || row.description().length() > 6000
                        || images.isEmpty() || images.size() > 10) {
                    throw SaleError.LISTING_PUBLISH_CONTENT_INVALID.exception();
                }
                validateImageKeys(images.stream().map(ImageRow::fileKey).toList());
                try {
                    images.forEach(image -> imageUrls.requirePublicImageReference(image.fileKey()));
                } catch (BizException invalid) {
                    throw switch (invalid.errorCode()) {
                        case INVALID_PARAMETER -> SaleError.LISTING_PUBLISH_IMAGE_EXPIRED.exception();
                        case OBJECT_STORAGE_UNAVAILABLE -> SaleError.LISTING_PUBLISH_STORAGE_UNAVAILABLE.exception(invalid);
                        default -> invalid;
                    };
                }
            }
        }
    }

    private SkuRow requireSku(String productCode, String skuCode, boolean requirePublished) {
        if (productCode == null || skuCode == null) {
            throw SaleError.LISTING_PRODUCT_REQUIRED.exception();
        }
        SkuRow sku = mapper.lockAvailableSku(productCode, skuCode, requirePublished);
        if (sku == null) {
            throw requirePublished
                    ? SaleError.LISTING_PUBLISH_SKU_UNAVAILABLE.exception()
                    : SaleError.LISTING_SKU_UNAVAILABLE.exception();
        }
        return sku;
    }

    private ListingRow requireVersion(String saleProductNo, long version) {
        ListingRow row = requireListing(mapper.lockListing(saleProductNo));
        if (row.version() != version) {
            throw changed();
        }
        return row;
    }

    private static ListingRow requireListing(ListingRow row) {
        if (row == null) {
            throw SaleError.LISTING_NOT_FOUND.exception();
        }
        return row;
    }

    private static BizException changed() {
        return SaleError.LISTING_VERSION_CONFLICT.exception();
    }

    private void replaceImages(String saleProductNo, long staffId, List<String> keys) {
        mapper.retireImages(saleProductNo, staffId);
        if (keys.isEmpty()) {
            return;
        }
        var images = new ArrayList<ImageRow>(keys.size());
        for (int order = 0; order < keys.size(); order++) {
            images.add(new ImageRow(idGenerator.nextId(), saleProductNo, keys.get(order),
                    imageUrls.publicImageUrl(keys.get(order)).orElse(""), order, order == 0, staffId));
        }
        if (mapper.insertImages(images) != images.size()) {
            throw new IllegalStateException("货架效果图未完整写入");
        }
    }

    private Map<String, List<ImageRow>> imagesFor(List<ListingRow> rows) {
        if (rows.isEmpty()) {
            return Map.of();
        }
        return mapper.images(rows.stream().map(ListingRow::saleProductNo).toList()).stream()
                .collect(Collectors.groupingBy(ImageRow::saleProductNo));
    }

    private static Image image(ImageRow row) {
        return new Image(row.fileKey(), null, row.sortOrder());
    }

    private static Image cover(List<ImageRow> rows) {
        return rows.stream().filter(ImageRow::cover).findFirst()
                .or(() -> rows.stream().findFirst()).map(CatalogListingService::image).orElse(null);
    }

    private record DraftUsage(Set<String> ordered, Set<String> linked) {}

    private DraftUsage draftUsage(List<ListingRow> rows, Actions actions) {
        if (!actions.delete() && !actions.edit()) {
            return new DraftUsage(Set.of(), Set.of());
        }
        var drafts = rows.stream().filter(CatalogListingService::deletable).map(ListingRow::saleProductNo).toList();
        return new DraftUsage(drafts.isEmpty() ? Set.of() : references.orderedListings(drafts),
                drafts.isEmpty() || !actions.edit() ? Set.of() : references.linkedListings(drafts));
    }

    private static Listing listingView(ListingRow row, List<ImageRow> images, Actions actions, DraftUsage usage) {
        boolean canDelete = deletable(row) && !usage.ordered().contains(row.saleProductNo());
        boolean canChangeSku = canDelete && neverPublished(row) && !usage.linked().contains(row.saleProductNo());
        return new Listing(row.saleProductNo(), row.productCode(), row.skuCode(), row.productName(),
                row.categoryCode(), row.categoryName(), row.spec(), row.baseUnit(), row.baseSalePrice(),
                row.saleUnitMode(), row.boxQty(), row.casePackQty(), row.defaultPackQty(), row.minSaleQty(),
                row.status(), row.description(),
                cover(images),
                images.stream().map(CatalogListingService::image).toList(), row.version(),
                instant(row.firstPublishedAt()), instant(row.publishedAt()), instant(row.offShelfAt()),
                allowedActions(row.status(), actions, canDelete, canChangeSku));
    }

    private static boolean deletable(ListingRow row) {
        return row.status() == ListingStatus.PENDING && row.firstPublishedAt() == null;
    }

    private static boolean neverPublished(ListingRow row) {
        return deletable(row) && row.publishedAt() == null && row.offShelfAt() == null;
    }

    private static List<ListingAction> allowedActions(
            ListingStatus status, Actions permissions, boolean deletable, boolean canChangeSku) {
        var actions = new ArrayList<ListingAction>(5);
        actions.add(ListingAction.VIEW);
        if (permissions.edit()) {
            actions.add(ListingAction.EDIT);
            if (canChangeSku) {
                actions.add(ListingAction.CHANGE_SKU);
            }
        }
        if (permissions.changeStatus()) {
            if (status == ListingStatus.ON_SALE) {
                actions.add(ListingAction.UNPUBLISH);
                actions.add(ListingAction.OFF_SHELF);
            } else {
                actions.add(ListingAction.PUBLISH);
            }
        }
        if (permissions.delete() && deletable) {
            actions.add(ListingAction.DELETE);
        }
        return List.copyOf(actions);
    }

    private static Offer offer(ListingRow row) {
        int packQty = row.saleUnitMode() == SaleUnitMode.CASE ? row.boxQty() : 1;
        BigDecimal price = row.baseSalePrice().multiply(BigDecimal.valueOf(packQty));
        String catalogVersion =
                row.version() + "." + row.skuVersion() + "." + row.spuVersion() + "." + row.categoryVersion();
        return new Offer(row.saleProductNo(), row.skuCode(), row.spec(), row.baseUnit(), row.saleUnitMode(),
                packQty, row.minSaleQty(), price, catalogVersion, price.signum() > 0);
    }

    private static long offset(int page, int size) {
        PageResponse.validate(page, size);
        return (page - 1L) * size;
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static Instant instant(LocalDateTime utc) {
        return utc == null ? null : utc.toInstant(ZoneOffset.UTC);
    }

    private static int casePackQty(Edit edit, int fallback) {
        if (edit.saleUnitMode() == SaleUnitMode.CASE) {
            return edit.boxQty();
        }
        return edit.casePackQty() == null ? Math.max(1, fallback) : edit.casePackQty();
    }

    private static Edit normalize(Edit value) {
        return normalize(value, false);
    }

    private static Edit normalize(Edit value, boolean editing) {
        if (value.saleUnitMode() == null || value.boxQty() < 1
                || (value.saleUnitMode() == SaleUnitMode.SINGLE && value.boxQty() != 1)) {
            throw SaleError.LISTING_BOX_QUANTITY_INVALID.field("boxQty");
        }
        Integer casePackQty = value.casePackQty();
        if (casePackQty != null && (casePackQty < 1
                || (value.saleUnitMode() == SaleUnitMode.CASE && casePackQty != value.boxQty()))) {
            throw SaleError.LISTING_CASE_QUANTITY_INVALID.field("casePackQty");
        }
        if (value.imageFileKeys() == null || (!editing && value.imageFileKeys().isEmpty())
                || value.imageFileKeys().size() > 10) {
            throw SaleError.LISTING_IMAGE_COUNT_INVALID.field("imageFileKeys");
        }
        List<String> keys = value.imageFileKeys().stream().map(CatalogListingService::clean).toList();
        validateImageKeys(keys);
        String description = clean(value.description());
        if (description == null || description.length() > 6000) {
            throw SaleError.LISTING_DESCRIPTION_INVALID.field("description");
        }
        return new Edit(clean(value.productCode()), clean(value.skuCode()), value.saleUnitMode(), value.boxQty(),
                casePackQty, value.status(), description, keys);
    }

    private static void validateImageKeys(List<String> keys) {
        if (keys.stream().anyMatch(key -> key == null || !FILE_KEY.matcher(key).matches()
                || key.endsWith("/") || key.contains("//") || key.contains("/../") || key.endsWith("/..")
                || key.contains("/./") || key.endsWith("/."))) {
            throw SaleError.LISTING_IMAGE_INVALID.field("imageFileKeys");
        }
        if (new HashSet<>(keys).size() != keys.size()) {
            throw SaleError.LISTING_IMAGE_DUPLICATE.field("imageFileKeys");
        }
    }

    private static void validateRequestKey(String requestKey) {
        if (requestKey == null || !REQUEST_KEY.matcher(requestKey).matches()) {
            throw SaleError.LISTING_REQUEST_KEY_INVALID.field("Idempotency-Key");
        }
    }

    private RequestRow reserveForNumber(long actorId, String action, String requestKey, String saleProductNo,
                                        Function<String, String> digestForNumber) {
        return reserve(actorId, action, requestKey, digestForNumber.apply(saleProductNo), previousHash -> {
            var numbers = mapper.numberAliases(saleProductNo);
            return numbers != null && Stream.of(
                            numbers.saleProductNo(), numbers.previousSaleProductNo(), numbers.legacySaleProductNo())
                    .filter(Objects::nonNull).map(digestForNumber).anyMatch(previousHash::equals);
        });
    }

    private RequestRow reserve(long actorId, String action, String requestKey, String requestHash) {
        return reserve(actorId, action, requestKey, requestHash, ignored -> false);
    }

    private RequestRow reserve(long actorId, String action, String requestKey, String requestHash,
                               Predicate<String> matchesAlternateHash) {
        validateRequestKey(requestKey);
        // 唯一约束串行化并发重试。占位与业务写入同事务，失败会一并回滚。
        mapper.claimRequest(idGenerator.nextId(), actorId, action, requestKey, requestHash);
        RequestRow existing = mapper.readRequest(actorId, action, requestKey);
        if (existing == null || (!requestHash.equals(existing.requestHash())
                && !matchesAlternateHash.test(existing.requestHash()))) {
            throw SaleError.LISTING_REQUEST_KEY_REUSED.exception();
        }
        return existing;
    }

    private void complete(long actorId, String action, String requestKey, ListingRow row) {
        mapper.completeRequest(actorId, action, requestKey, row.saleProductNo(), row.version(),
                row.status(), row.updatedAt());
    }

    private static Mutation<Saved> saved(RequestRow request) {
        return new Mutation<>(new Saved(request.saleProductNo(), request.resultVersion()), true);
    }

    private static List<String> body(Edit edit, String... context) {
        var fields = new ArrayList<String>();
        for (String value : context) {
            fields.add(Objects.toString(value, ""));
        }
        fields.add(edit.saleUnitMode().name());
        fields.add(Integer.toString(edit.boxQty()));
        fields.add(edit.description());
        fields.addAll(edit.imageFileKeys());
        // 保持省略新字段的既有幂等摘要，显式整箱件数则纳入变更判定。
        if (edit.casePackQty() != null) {
            fields.add("casePackQty=" + edit.casePackQty());
        }
        return fields;
    }

    private static String digest(List<String> values) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (String value : values) {
                byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
                digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
                digest.update(bytes);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }
}
