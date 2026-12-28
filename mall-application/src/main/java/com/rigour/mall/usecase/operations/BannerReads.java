package com.rigour.mall.usecase.operations;

import com.rigour.mall.catalog.api.ListingCatalog;
import com.rigour.mall.catalog.api.ListingCatalog.PublishedListing;
import com.rigour.mall.catalog.api.dto.Category;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.operations.api.Banners;
import com.rigour.mall.operations.api.Banners.Banner;
import com.rigour.mall.operations.api.Banners.Draft;
import com.rigour.mall.operations.api.Banners.Phase;
import com.rigour.mall.operations.api.Banners.Status;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class BannerReads {
    @Schema(name = "BannerNeighbor")
    public record Neighbor(String id, long version) {}
    @Schema(name = "BannerSummary")
    public record Summary(long total, long enabled, long visible, long pending, long disabled) {}

    @Schema(name = "BannerAdminRow", description = "管理端配置。正文仅在详情返回，邻居按全局顺序计算")
    public record AdminRow(String id, String title, String subtitle, String content, String imageUrl,
                           String targetType, String categoryCode, String saleProductNo, String categoryName,
                           String productName, String buttonText, Instant startAt, Instant endAt,
                           Status status, Phase displayPhase, boolean visible, String invalidReason, int sortOrder,
                           boolean canMoveUp, boolean canMoveDown, Neighbor previous, Neighbor next,
                           long version, Instant updatedAt, String updatedBy) {}

    @Schema(name = "BannerPage")
    public record Page(List<AdminRow> items, long total, int page, int size, Summary summary,
                       Instant serverTime, Instant nextChangeAt) {}

    @Schema(name = "BannerOption")
    public record Option(String categoryCode, String categoryName) {}
    @Schema(name = "BannerCard")
    public record Card(String id, String title, String subtitle, String imageUrl, Instant endAt) {}
    @Schema(name = "BannerHome")
    public record Home(@Schema(description = "轮播秒数，只允许 3 或 5") int intervalSeconds, Instant serverTime,
                       @Schema(description = "最近的有效开始或结束边界，无后续排期为空") Instant nextChangeAt,
                       List<Card> items) {}
    @Schema(name = "BannerTarget")
    public record Target(@Schema(allowableValues = {"ALL_CATEGORIES", "CATEGORY", "LISTING"}) String type,
                         String categoryCode, String saleProductNo, String buttonText) {}
    @Schema(name = "BannerArticle")
    public record Article(String id, String title, String subtitle, String imageUrl,
                          @Schema(description = "纯文本，支持 # 至 ### 标题和 - 或 * 项目列表，禁止解释 HTML")
                          String content, Instant endAt, Target target) {}

    private record Destination(String categoryName, String productName, String buttonText, String problem) {}
    private record Checked(String url, Destination target, String problem, Phase phase) {}

    private final Banners banners;
    private final ListingCatalog catalog;
    private final BannerImages images;
    private final HomeCache cache;

    public BannerReads(Banners banners, ListingCatalog catalog, BannerImages images, HomeCache cache) {
        this.banners = banners;
        this.catalog = catalog;
        this.images = images;
        this.cache = cache;
    }

    public List<Option> categories() {
        return catalog.publishedCategories().stream().map(c -> new Option(c.categoryCode(), c.categoryName())).toList();
    }

    public PageResponse<PublishedListing> listings(String categoryCode, String keyword, int page, int size) {
        return catalog.buyableOptions(categoryCode, keyword, page, size);
    }

    public Page page(int page, int size) {
        PageResponse.validate(page, size);
        LocalDateTime now = now();
        var counts = banners.counts();
        long offset = (page - 1L) * size;
        // 取分页边界外各一条，跨页操作也有真实邻居及其版本。
        int before = offset == 0 ? 0 : 1;
        var rows = banners.list(offset - before, size + before + 1);
        var candidates = banners.candidates(now);
        var all = new ArrayList<>(candidates);
        all.addAll(rows);
        var checked = adminChecks(all, now);
        var items = new ArrayList<AdminRow>();
        for (int i = before; i < rows.size() && i < size + before; i++) {
            var row = rows.get(i);
            items.add(admin(row, checked.get(row.id()), neighbor(rows, i - 1), neighbor(rows, i + 1), false));
        }
        long visible = candidates.stream().filter(row -> checked.get(row.id()).phase() == Phase.ACTIVE).count();
        var summary = new Summary(counts.total(), counts.enabled(), visible, counts.pending(), counts.disabled());
        return new Page(items, counts.total(), page, size, summary, instant(now), boundary(candidates, checked));
    }

    public AdminRow detail(long id) {
        var row = banners.get(id);
        return admin(row, adminChecks(List.of(row), now()).get(id), null, null, true);
    }

    private static Neighbor neighbor(List<Banner> rows, int position) {
        if (position < 0 || position >= rows.size()) {
            return null;
        }
        var row = rows.get(position);
        return new Neighbor(Long.toString(row.id()), row.version());
    }

    private static AdminRow admin(Banner row, Checked value, Neighbor previous, Neighbor next, boolean detail) {
        var target = value.target();
        return new AdminRow(Long.toString(row.id()), row.title(), row.subtitle(), detail ? row.content() : null,
                value.url(), row.targetType(), row.categoryCode(), row.saleProductNo(), target.categoryName(),
                target.productName(), target.buttonText(), instant(row.startAt()), instant(row.endAt()), row.status(),
                value.phase(), value.phase() == Phase.ACTIVE, value.problem(), row.sortOrder(),
                previous != null, next != null, previous, next, row.version(), instant(row.updatedAt()),
                row.updatedBy() == null ? null : row.updatedBy().toString());
    }

    public Home home() {
        LocalDateTime now = now();
        var rows = cache.banners(now, () -> banners.candidates(now));
        var checked = check(rows, now);
        var cards = rows.stream().filter(row -> checked.get(row.id()).phase() == Phase.ACTIVE)
                .map(row -> new Card(Long.toString(row.id()), row.title(), row.subtitle(),
                        checked.get(row.id()).url(), instant(row.endAt())))
                .toList();
        return new Home(banners.setting().intervalSeconds(), instant(now), boundary(rows, checked), cards);
    }

    public Article article(long id) {
        var row = banners.get(id);
        var now = now();
        if (!row.enabled() || row.endAt() == null || row.phase(now, true) != Phase.ACTIVE) {
            throw unavailable();
        }
        var value = check(List.of(row), now).get(id);
        if (value.phase() != Phase.ACTIVE) {
            throw unavailable();
        }
        return new Article(Long.toString(id), row.title(), row.subtitle(), value.url(), row.content(),
                instant(row.endAt()), new Target(row.targetType(), row.categoryCode(), row.saleProductNo(),
                value.target().buttonText()));
    }

    private static BizException unavailable() {
        return BizException.notFound("活动已结束或暂不可用");
    }

    void requirePublishable(Banner row) {
        var result = check(List.of(row), now()).get(row.id());
        if (result.problem() != null) {
            throw BizException.stateConflict(result.problem());
        }
    }

    void validate(Draft draft) {
        String field = draft.invalidField();
        if (field != null) {
            throw new BannerFieldError(field, switch (field) {
                case "content" -> "正文须为 1 至 20000 字的安全文本，不允许 HTML 或图文链接";
                case "endAt" -> "截止时间必须晚于开始时间";
                default -> field + " 缺失、过长或与目标类型不匹配";
            });
        }
        var target = directory(List.of(draft)).resolve(draft);
        if (target.problem() != null) {
            throw new BannerFieldError(target.productName() == null && "LISTING".equals(draft.targetType())
                    ? "saleProductNo" : "categoryCode", target.problem());
        }
    }

    private Map<Long, Checked> check(List<Banner> rows, LocalDateTime now) {
        return check(rows, now, images.urls(rows), null);
    }

    private Map<Long, Checked> adminChecks(List<Banner> rows, LocalDateTime now) {
        try {
            return check(rows, now);
        } catch (BizException ex) {
            if (ex.errorCode() != ErrorCode.OBJECT_STORAGE_UNAVAILABLE) {
                throw ex;
            }
            // 公桶配置故障仍允许运营查看并紧急下架，公开读取及上架校验继续失败关闭。
            return check(rows, now, Map.of(), "公桶暂不可用，无法核实图片");
        }
    }

    private Map<Long, Checked> check(List<Banner> rows, LocalDateTime now, Map<Long, String> urls, String error) {
        var directory = directory(rows.stream().map(Banner::draft).toList());
        return rows.stream().collect(Collectors.toMap(Banner::id, row -> {
            var target = directory.resolve(row.draft());
            String url = urls.get(row.id());
            String problem = target.problem();
            if (!row.complete() || url == null) {
                problem = error == null ? "活动资料待完善，请核对正文、图片及目标" : error;
            }
            return new Checked(url, target, problem, row.phase(now, problem == null));
        }, (first, second) -> first));
    }

    // 批量读取公开目录。确实缺失时隐藏，目录异常应中止请求，不能写回下架。
    private Directory directory(List<Draft> drafts) {
        var numbers = drafts.stream().map(Draft::saleProductNo).filter(n -> n != null).distinct().toList();
        var products = catalog.buyableListings(numbers).stream()
                .collect(Collectors.toMap(PublishedListing::saleProductNo, Function.identity()));
        List<Category> categories = drafts.stream().anyMatch(d -> d.categoryCode() != null)
                ? catalog.publishedCategories() : List.of();
        return new Directory(categories.stream().collect(Collectors.toMap(Category::categoryCode, Category::categoryName)),
                products);
    }

    private record Directory(Map<String, String> categories, Map<String, PublishedListing> listings) {
        Destination resolve(Draft draft) {
            if ("ALL_CATEGORIES".equals(draft.targetType())) {
                return new Destination(null, null, "浏览全部品类", null);
            }
            String category = draft.categoryCode() == null ? null : categories.get(draft.categoryCode());
            if (category == null) {
                return new Destination(null, null, null, "品类暂不可用");
            }
            if ("CATEGORY".equals(draft.targetType())) {
                return new Destination(category, null, "浏览" + category, null);
            }
            var product = draft.saleProductNo() == null ? null : listings.get(draft.saleProductNo());
            if (product == null || !product.categoryCode().equals(draft.categoryCode())) {
                return new Destination(category, null, null, "商品已失效或不属于所选品类");
            }
            return new Destination(category, product.productName(), "查看商品 · " + product.productName(), null);
        }
    }

    private static Instant boundary(List<Banner> rows, Map<Long, Checked> checked) {
        return rows.stream().filter(row -> checked.get(row.id()).problem() == null)
                .map(row -> checked.get(row.id()).phase() == Phase.SCHEDULED ? row.startAt() : row.endAt())
                .min(LocalDateTime::compareTo).map(BannerReads::instant).orElse(null);
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }

    private static Instant instant(LocalDateTime time) {
        return time == null ? null : time.toInstant(ZoneOffset.UTC);
    }
}
