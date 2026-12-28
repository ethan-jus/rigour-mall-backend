package com.rigour.mall.usecase.operations;

import com.rigour.mall.catalog.api.ListingCatalog;
import com.rigour.mall.catalog.api.ListingCatalog.HotCard;
import com.rigour.mall.catalog.api.ListingCatalog.PublishedListing;
import com.rigour.mall.catalog.api.dto.Category;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.operations.api.HomeHot;
import com.rigour.mall.operations.api.HomeHot.Draft;
import com.rigour.mall.operations.api.HomeHot.Manual;
import com.rigour.mall.operations.api.HomeHot.Mode;
import com.rigour.mall.operations.api.HomeHot.Phase;
import com.rigour.mall.operations.api.HomeHot.Status;
import com.rigour.mall.operations.api.HomeHot.Threshold;
import com.rigour.mall.usecase.catalog.ListingImageLinks;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class HomeHotReads {
    @Schema(name = "HomeHotSummary")
    public record Summary(long total, long enabled, long visible, long pending, long disabled) {}

    @Schema(name = "HomeHotModeView")
    public record ModeView(Mode mode, int defaultThreshold, long version) {}

    @Schema(name = "HomeHotThresholdRow")
    public record ThresholdRow(String saleProductNo, String categoryCode, String categoryName, String name,
                               String imageUrl, BigDecimal priceFrom, long orderCount, int threshold,
                               boolean eligible, Long version) {}

    @Schema(name = "HomeHotThresholdPage", description = "按成交订单数倒序，严格超过阈值入榜")
    public record ThresholdPage(Mode mode, int defaultThreshold, Instant serverTime, List<ThresholdRow> items) {}

    @Schema(name = "HomeHotManualRow")
    public record ManualRow(String id, String saleProductNo, String categoryCode, String categoryName,
                            String productName, String imageUrl, BigDecimal priceFrom, int rowNo, int position,
                            Instant startAt, Instant endAt, Instant firstEnabledAt,
                            Status status, Phase displayPhase, boolean visible,
                            String invalidReason, long version, Instant updatedAt, String updatedBy) {}

    @Schema(name = "HomeHotManualPage")
    public record ManualPage(List<ManualRow> items, long total, int page, int size, Summary summary,
                             Instant serverTime, Instant nextChangeAt) {}

    @Schema(name = "HomeHotOption")
    public record Option(String categoryCode, String categoryName) {}

    @Schema(name = "HomeHotCard")
    public record Card(String saleProductNo, String categoryCode, String name, String imageUrl,
                       BigDecimal priceFrom, int rowNo, int position) {}

    @Schema(name = "HomeHotHome")
    public record Home(Mode mode, Instant serverTime,
                       @Schema(description = "最近的有效开始或结束边界，自动推荐时为空") Instant nextChangeAt,
                       List<Card> items) {}

    private final HomeHot hot;
    private final ListingCatalog catalog;
    private final ListingImageLinks imageLinks;
    private final HotSalesStatistics statistics;
    private final HomeCache cache;

    public HomeHotReads(HomeHot hot, ListingCatalog catalog, ListingImageLinks imageLinks,
                        HotSalesStatistics statistics, HomeCache cache) {
        this.hot = hot;
        this.catalog = catalog;
        this.imageLinks = imageLinks;
        this.statistics = statistics;
        this.cache = cache;
    }

    public ModeView mode() {
        var setting = hot.setting();
        return new ModeView(setting.mode(), setting.defaultThreshold(), setting.version());
    }

    public ThresholdPage thresholds() {
        var setting = hot.setting();
        var cards = cards();
        var counts = statistics.countsBySaleProduct();
        var saved = hot.thresholds().stream()
                .collect(Collectors.toMap(Threshold::saleProductNo, Function.identity(), (a, b) -> a));
        var items = cards.values().stream().map(card -> {
            var row = saved.get(card.saleProductNo());
            int threshold = row == null ? setting.defaultThreshold() : row.threshold();
            long count = counts.getOrDefault(card.saleProductNo(), 0L);
            return new ThresholdRow(card.saleProductNo(), card.categoryCode(), card.categoryName(),
                    card.productName(), imageUrl(card), card.priceFrom(), count, threshold, count > threshold,
                    row == null ? null : row.version());
        }).sorted(Comparator.comparingLong(ThresholdRow::orderCount).reversed()
                .thenComparing(ThresholdRow::saleProductNo)).toList();
        return new ThresholdPage(setting.mode(), setting.defaultThreshold(), instant(now()), items);
    }

    public ManualPage manuals(int page, int size) {
        PageResponse.validate(page, size);
        LocalDateTime now = now();
        var counts = hot.manualCounts();
        var cards = cards();
        var items = hot.manuals((page - 1L) * size, size).stream()
                .map(row -> manual(row, cards, now)).toList();
        var candidates = hot.manualCandidates(now);
        long visible = candidates.stream().filter(row -> {
            var card = cards.get(row.saleProductNo());
            return card != null && row.phase(now, true) == Phase.ACTIVE;
        }).count();
        var summary = new Summary(counts.total(), counts.enabled(), visible, counts.pending(), counts.disabled());
        return new ManualPage(items, counts.total(), page, size, summary, instant(now),
                boundary(candidates, cards, now));
    }

    public ManualRow manualDetail(long id) {
        return manual(hot.getManual(id), cards(), now());
    }

    public List<Option> categories() {
        return catalog.publishedCategories().stream().map(c -> new Option(c.categoryCode(), c.categoryName())).toList();
    }

    public PageResponse<PublishedListing> listings(String categoryCode, String keyword, int page, int size) {
        return catalog.buyableOptions(categoryCode, keyword, page, size);
    }

    public Home home() {
        LocalDateTime now = now();
        var setting = hot.setting();
        var cards = cards();
        if (setting.mode() == Mode.MANUAL) {
            var candidates = hot.manualCandidates(now);
            var slots = new HashSet<String>();
            var products = new HashSet<String>();
            var items = new ArrayList<Card>();
            for (var row : candidates) {
                var card = cards.get(row.saleProductNo());
                if (card == null || row.rowNo() == null || row.position() == null
                        || row.phase(now, true) != Phase.ACTIVE) {
                    continue;
                }
                if (!slots.add(row.rowNo() + ":" + row.position()) || !products.add(card.productCode())) {
                    continue;
                }
                items.add(new Card(card.saleProductNo(), card.categoryCode(), card.productName(), imageUrl(card),
                        card.priceFrom(), row.rowNo(), row.position()));
            }
            return new Home(setting.mode(), instant(now), boundary(candidates, cards, now), items);
        }
        var counts = cache.sales(now, statistics::countsBySaleProduct);
        var thresholds = hot.thresholds().stream()
                .collect(Collectors.toMap(Threshold::saleProductNo, Threshold::threshold, (a, b) -> a));
        var eligible = cards.values().stream()
                .filter(card -> counts.getOrDefault(card.saleProductNo(), 0L)
                        > thresholds.getOrDefault(card.saleProductNo(), setting.defaultThreshold()))
                .sorted(Comparator.comparingLong((HotCard card) -> counts.getOrDefault(card.saleProductNo(), 0L))
                        .reversed().thenComparing(HotCard::saleProductNo))
                .toList();
        var items = new ArrayList<Card>(eligible.size());
        for (int i = 0; i < eligible.size(); i++) {
            var card = eligible.get(i);
            items.add(new Card(card.saleProductNo(), card.categoryCode(), card.productName(), imageUrl(card),
                    card.priceFrom(), i / 2 + 1, i % 2 + 1));
        }
        return new Home(setting.mode(), instant(now), null, items);
    }

    void validate(Draft draft) {
        String field = draft.invalidField();
        if (field != null) {
            throw new HomeFieldError(field, switch (field) {
                case "saleProductNo" -> "请选择公开可买的在售商品";
                case "rowNo" -> "排号须为 1 至 9999 的整数";
                case "position" -> "每排位置仅支持 1 或 2";
                default -> "请填写完整的展示开始和结束时间，截止必须晚于开始";
            });
        }
    }

    boolean isBuyable(String saleProductNo) {
        return saleProductNo != null && card(saleProductNo) != null;
    }

    HotCard requireBuyable(String saleProductNo) {
        var card = saleProductNo == null ? null : card(saleProductNo);
        if (card == null) {
            throw new HomeFieldError("saleProductNo", "请选择公开可买的在售商品");
        }
        return card;
    }

    /** 单商品卡片，不在公开可买货架中时返回 null。 */
    HotCard card(String saleProductNo) {
        return catalog.buyableCards().stream().filter(card -> card.saleProductNo().equals(saleProductNo))
                .findFirst().orElse(null);
    }

    /** 货架对应商品编码，不要求当前可买；用于同 SPU 排期冲突核对。 */
    String productCode(String saleProductNo) {
        return catalog.productCode(saleProductNo);
    }

    private ManualRow manual(Manual row, Map<String, HotCard> cards, LocalDateTime now) {
        var card = cards.get(row.saleProductNo());
        boolean complete = row.rowNo() != null && row.position() != null
                && row.startAt() != null && row.endAt() != null;
        boolean valid = card != null;
        var phase = row.phase(now, valid && complete);
        String invalidReason = !valid ? "商品已失效或已下架，请重新选择"
                : !complete ? "历史配置缺少排期或排位，请编辑补齐" : null;
        return new ManualRow(Long.toString(row.id()), row.saleProductNo(),
                card == null ? null : card.categoryCode(), card == null ? null : card.categoryName(),
                card == null ? null : card.productName(), card == null ? null : imageUrl(card),
                card == null ? null : card.priceFrom(), row.rowNo() == null ? 0 : row.rowNo(),
                row.position() == null ? 0 : row.position(), instant(row.startAt()),
                instant(row.endAt()), instant(row.firstEnabledAt()), row.status(), phase, phase == Phase.ACTIVE,
                invalidReason, row.version(), instant(row.updatedAt()),
                row.updatedBy() == null ? null : row.updatedBy().toString());
    }

    Map<String, HotCard> cards() {
        return catalog.buyableCards().stream().collect(Collectors.toMap(HotCard::saleProductNo, Function.identity(),
                (a, b) -> a, LinkedHashMap::new));
    }

    private String imageUrl(HotCard card) {
        return card.coverFileKey() == null ? null : imageLinks.previewUrl(card.coverFileKey());
    }

    private static Instant boundary(List<Manual> candidates, Map<String, HotCard> cards, LocalDateTime now) {
        return candidates.stream().filter(row -> cards.containsKey(row.saleProductNo()))
                .map(row -> row.phase(now, true) == Phase.SCHEDULED ? row.startAt() : row.endAt())
                .min(LocalDateTime::compareTo).map(HomeHotReads::instant).orElse(null);
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }

    private static Instant instant(LocalDateTime time) {
        return time == null ? null : time.toInstant(ZoneOffset.UTC);
    }
}
