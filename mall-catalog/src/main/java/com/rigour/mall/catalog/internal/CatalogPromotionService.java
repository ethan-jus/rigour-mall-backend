package com.rigour.mall.catalog.internal;

import com.rigour.mall.catalog.api.SaleError;
import com.rigour.mall.catalog.api.CatalogOrderReferences;
import com.rigour.mall.catalog.api.PromotionCatalog;
import com.rigour.mall.catalog.api.dto.Mutation;
import com.rigour.mall.catalog.api.enums.SaleUnitMode;
import com.rigour.mall.catalog.api.promotion.PromotionDefaultEdit;
import com.rigour.mall.catalog.api.promotion.PromotionEdit;
import com.rigour.mall.catalog.api.promotion.PromotionFilters;
import com.rigour.mall.catalog.api.promotion.PromotionItem;
import com.rigour.mall.catalog.api.promotion.PromotionItemInput;
import com.rigour.mall.catalog.api.promotion.PromotionPage;
import com.rigour.mall.catalog.api.promotion.PromotionRule;
import com.rigour.mall.catalog.api.promotion.PromotionRuleStatus;
import com.rigour.mall.catalog.api.promotion.PromotionRuleType;
import com.rigour.mall.catalog.api.promotion.PromotionSaved;
import com.rigour.mall.catalog.internal.model.PromotionLineInsert;
import com.rigour.mall.catalog.internal.model.PromotionLineRow;
import com.rigour.mall.catalog.internal.model.PromotionRuleInsert;
import com.rigour.mall.catalog.internal.model.PromotionRuleRow;
import com.rigour.mall.catalog.internal.model.PromotionSkuRow;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** 维护小程序渠道的买赠主表、规格换算和写入幂等状态。 */
@Service
class CatalogPromotionService implements PromotionCatalog {
    private static final Pattern REQUEST_KEY = Pattern.compile("[A-Za-z0-9._:-]{1,128}");
    private static final String CONDITION = "CONDITION";
    private static final String GIFT = "GIFT";

    private final CatalogPromotionMapper mapper;
    private final IdGenerator ids;
    private final CatalogOrderReferences references;
    private final JsonMapper resultMapper = JsonMapper.builder().build();

    CatalogPromotionService(CatalogPromotionMapper mapper, IdGenerator ids, CatalogOrderReferences references) {
        this.references = references;
        this.mapper = mapper;
        this.ids = ids;
    }

    @Override
    @Transactional(readOnly = true)
    public PromotionPage list(PromotionFilters filters) {
        if (filters.page() < 1) {
            throw SaleError.PROMOTION_PAGE_INVALID.field("page");
        }
        if (filters.size() < 1 || filters.size() > 100) {
            throw SaleError.PROMOTION_PAGE_SIZE_INVALID.field("size");
        }
        var search = new PromotionFilters(clean(filters.keyword(), 100, "keyword", "促销搜索关键词"),
                filters.status(), filters.page(), filters.size());
        var ordinary = mapper.list(search, (long) (search.page() - 1) * search.size());
        var defaultRule = mapper.defaultRule();
        var ruleNos = new ArrayList<>(ordinary.stream().map(PromotionRuleRow::ruleNo).toList());
        if (defaultRule != null) {
            ruleNos.add(defaultRule.ruleNo());
        }
        Map<String, List<PromotionLineRow>> lines = ruleNos.isEmpty()
                ? Map.of()
                : mapper.lines(ruleNos).stream().collect(Collectors.groupingBy(PromotionLineRow::ruleNo));
        var drafts = ordinary.stream().filter(row -> row.activatedTime() == null).map(PromotionRuleRow::ruleNo).toList();
        var ordered = drafts.isEmpty() ? Set.<String>of() : references.orderedPromotions(drafts);
        return new PromotionPage(defaultRule == null ? null : view(defaultRule, lines.getOrDefault(defaultRule.ruleNo(), List.of()), false),
                ordinary.stream().map(row -> view(row, lines.getOrDefault(row.ruleNo(), List.of()), ordered.contains(row.ruleNo()))).toList(),
                mapper.count(search), mapper.activeCount(), search.page(), search.size());
    }

    @Override
    @Transactional(readOnly = true)
    public PromotionRule detail(String ruleNo) {
        var row = requireRule(mapper.detail(ruleNo));
        boolean ordered = row.activatedTime() == null && row.ruleType() == PromotionRuleType.PRODUCT_GIFT
                && !references.orderedPromotions(List.of(row.ruleNo())).isEmpty();
        return view(row, mapper.lines(List.of(row.ruleNo())), ordered);
    }

    @Override
    @Transactional
    public Mutation<PromotionSaved> create(long staffId, PromotionEdit input, String requestKey) {
        var edit = normalize(input);
        return write(staffId, "CREATE", requestKey, PromotionSaved.class, () -> {
            long id = ids.nextId();
            String ruleNo = CatalogBusinessCode.PROMOTION.format(id);
            var condition = newLine(ruleNo, CONDITION, edit.condition(), staffId);
            var gift = newLine(ruleNo, GIFT, edit.gift(), staffId);
            String name = edit.name() == null ? "商品买赠 " + condition.skuCode() : edit.name();
            insertRule(new PromotionRuleInsert(id, ruleNo, PromotionRuleType.PRODUCT_GIFT,
                    name, edit.minOrderAmount(), staffId));
            insertLine(condition);
            insertLine(gift);
            return new PromotionSaved(ruleNo, 1);
        }, edit);
    }

    @Override
    @Transactional
    public Mutation<PromotionSaved> update(long staffId, String ruleNo, long version, PromotionEdit input,
                                           boolean mayChangeStatus, String requestKey) {
        var edit = normalize(input);
        return write(staffId, "EDIT", requestKey, PromotionSaved.class, () -> {
            var row = locked(ruleNo, version);
            requireOrdinary(row);
            requireLiveEdit(row, mayChangeStatus);
            var condition = newLine(row.ruleNo(), CONDITION, edit.condition(), staffId);
            var gift = newLine(row.ruleNo(), GIFT, edit.gift(), staffId);
            String name = edit.name() == null ? row.name() : edit.name();
            var saved = save(row, name, edit.minOrderAmount(), row.status(), row.activatedTime(), staffId);
            mapper.retireLines(row.ruleNo(), staffId);
            insertLine(condition);
            insertLine(gift);
            return saved;
        }, ruleNo, version, edit);
    }

    @Override
    @Transactional
    public Mutation<PromotionSaved> delete(long staffId, String ruleNo, long version, String requestKey) {
        return write(staffId, "DELETE", requestKey, PromotionSaved.class, () -> {
            var row = locked(ruleNo, version);
            requireOrdinary(row);
            if (row.activatedTime() != null) {
                throw SaleError.PROMOTION_PREVIOUSLY_ACTIVE.exception();
            }
            if (!references.orderedPromotions(List.of(row.ruleNo())).isEmpty()) {
                throw SaleError.PROMOTION_ORDER_REFERENCED.exception();
            }
            requireUpdated(mapper.deleteRule(row.ruleNo(), row.version(), staffId));
            mapper.retireLines(row.ruleNo(), staffId);
            return new PromotionSaved(row.ruleNo(), row.version() + 1);
        }, ruleNo, version);
    }

    @Override
    @Transactional
    public Mutation<PromotionSaved> saveDefault(long staffId, long version, PromotionDefaultEdit input,
                                                boolean mayChangeStatus, String requestKey) {
        var edit = input.enabled()
                ? new PromotionDefaultEdit(true, normalizeOptionalAmount(input.minOrderAmount()), normalizeOptionalItem(input.gift()))
                : new PromotionDefaultEdit(false, null, null);
        return write(staffId, "DEFAULT", requestKey, PromotionSaved.class,
                () -> saveDefault(staffId, version, edit, mayChangeStatus), version, edit);
    }

    private PromotionSaved saveDefault(long staffId, long version, PromotionDefaultEdit edit, boolean mayChangeStatus) {
        var current = mapper.defaultRule();
        if (current == null) {
            if (version != 0) {
                throw staleVersion();
            }
            return edit.enabled() ? createDefault(staffId, edit) : null;
        }

        var row = locked(current.ruleNo(), version);
        requireLiveEdit(row, mayChangeStatus);
        if (!edit.enabled()) {
            if (row.status() == PromotionRuleStatus.DISABLED) {
                return new PromotionSaved(row.ruleNo(), row.version());
            }
            return save(row, row.name(), row.minOrderAmount(), PromotionRuleStatus.DISABLED, row.activatedTime(), staffId);
        }

        BigDecimal minimum = edit.minOrderAmount() == null ? row.minOrderAmount() : edit.minOrderAmount();
        var gift = edit.gift() == null ? null : newLine(row.ruleNo(), GIFT, edit.gift(), staffId);
        positiveDefault(minimum);
        if (gift == null) {
            var currentGift = item(mapper.lines(List.of(row.ruleNo())), GIFT);
            if (currentGift == null) {
                throw SaleError.PROMOTION_DEFAULT_GIFT_REQUIRED.field("gift");
            }
            validateSavedItem(currentGift, GIFT);
        }
        var saved = save(row, row.name(), minimum, PromotionRuleStatus.DRAFT, row.activatedTime(), staffId);
        if (gift != null) {
            mapper.retireLines(row.ruleNo(), staffId);
            insertLine(gift);
        }
        return saved;
    }

    private PromotionSaved createDefault(long staffId, PromotionDefaultEdit edit) {
        BigDecimal minimum = positiveDefault(edit.minOrderAmount());
        if (edit.gift() == null) {
            throw SaleError.PROMOTION_DEFAULT_GIFT_REQUIRED.field("gift");
        }
        long id = ids.nextId();
        String ruleNo = CatalogBusinessCode.DEFAULT_PROMOTION;
        var gift = newLine(ruleNo, GIFT, edit.gift(), staffId);
        try {
            insertRule(new PromotionRuleInsert(id, ruleNo, PromotionRuleType.DEFAULT_GIFT,
                    "默认满额赠", minimum, staffId));
        } catch (DuplicateKeyException conflict) {
            throw staleVersion();
        }
        insertLine(gift);
        return new PromotionSaved(ruleNo, 1);
    }

    @Override
    @Transactional
    public Mutation<PromotionRule> changeStatus(long staffId, String ruleNo, long version, boolean active,
                                                 String requestKey) {
        return write(staffId, "STATUS", requestKey, PromotionRule.class, () -> {
            var row = locked(ruleNo, version);
            var lines = mapper.lines(List.of(row.ruleNo()));
            if (active) {
                if (row.ruleType() == PromotionRuleType.DEFAULT_GIFT && row.status() == PromotionRuleStatus.DISABLED) {
                    throw SaleError.PROMOTION_DEFAULT_DISABLED.exception();
                }
                if (row.status() != PromotionRuleStatus.ACTIVE) {
                    requireActivatable(row, lines);
                    save(row, row.name(), row.minOrderAmount(), PromotionRuleStatus.ACTIVE,
                            LocalDateTime.now(ZoneOffset.UTC), staffId);
                }
            } else if (row.status() == PromotionRuleStatus.ACTIVE) {
                save(row, row.name(), row.minOrderAmount(), PromotionRuleStatus.DRAFT, row.activatedTime(), staffId);
            }
            return detail(row.ruleNo());
        }, ruleNo, version, active);
    }

    private void insertRule(PromotionRuleInsert rule) {
        if (mapper.insertRule(rule) != 1) {
            throw new IllegalStateException("买赠规则主记录未写入");
        }
    }

    private void insertLine(PromotionLineInsert line) {
        if (mapper.insertLine(line) != 1) {
            throw new IllegalStateException("买赠规则商品明细未写入");
        }
    }

    private void requireActivatable(PromotionRuleRow row, List<PromotionLineRow> lines) {
        var gift = item(lines, GIFT);
        if (gift == null) {
            throw SaleError.PROMOTION_GIFT_REQUIRED.exception();
        }
        validateSavedItem(gift, GIFT);
        if (row.ruleType() == PromotionRuleType.PRODUCT_GIFT) {
            var condition = item(lines, CONDITION);
            if (condition == null) {
                throw SaleError.PROMOTION_CONDITION_REQUIRED.exception();
            }
            validateSavedItem(condition, CONDITION);
        } else {
            positiveDefault(row.minOrderAmount());
        }
    }

    private void validateSavedItem(PromotionItem item, String role) {
        var sku = requireSku(item.skuCode(), role);
        int packQty = item.unitMode() == SaleUnitMode.SINGLE ? 1 : sku.packQty();
        // 生效时按当前有效箱规复核，避免历史数量与新箱规相乘后溢出。
        if (item.quantity() < 1 || packQty < 1 || (long) item.quantity() * packQty > Integer.MAX_VALUE) {
            throw SaleError.PROMOTION_QUANTITY_OVERFLOW.exception();
        }
    }

    private PromotionLineInsert newLine(String ruleNo, String role, PromotionItemInput item, long staffId) {
        var sku = requireSku(item.skuCode(), role);
        int packQty = item.unitMode() == SaleUnitMode.SINGLE ? 1 : sku.packQty();
        if (packQty < 1 || (long) item.quantity() * packQty > Integer.MAX_VALUE) {
            throw GIFT.equals(role)
                    ? SaleError.PROMOTION_GIFT_QUANTITY_INVALID.field("gift.quantity")
                    : SaleError.PROMOTION_CONDITION_QUANTITY_INVALID.field("condition.quantity");
        }
        return new PromotionLineInsert(ids.nextId(), ruleNo, role, sku.skuCode(), item.quantity(),
                item.unitMode(), packQty, staffId);
    }

    private PromotionSkuRow requireSku(String skuCode, String role) {
        var sku = mapper.lockActiveSku(skuCode);
        if (sku == null) {
            throw GIFT.equals(role)
                    ? SaleError.PROMOTION_GIFT_UNAVAILABLE.exception()
                    : SaleError.PROMOTION_CONDITION_UNAVAILABLE.exception();
        }
        return sku;
    }

    private PromotionSaved save(PromotionRuleRow row, String name, BigDecimal minimum, PromotionRuleStatus status,
                                LocalDateTime activatedAt, long staffId) {
        requireUpdated(mapper.updateRule(row.ruleNo(), row.version(), name, minimum, status, activatedAt, staffId));
        return new PromotionSaved(row.ruleNo(), row.version() + 1);
    }

    private PromotionRuleRow locked(String ruleNo, long version) {
        var row = requireRule(mapper.lockRule(ruleNo));
        if (row.version() != version) {
            throw staleVersion();
        }
        return row;
    }

    private static PromotionRuleRow requireRule(PromotionRuleRow row) {
        if (row == null) {
            throw SaleError.PROMOTION_NOT_FOUND.exception();
        }
        return row;
    }

    // 普通规则编辑立即生效，默认满额赠保存后回到待生效或关闭。必须在锁定当前版本后校验。
    private static void requireLiveEdit(PromotionRuleRow row, boolean mayChangeStatus) {
        if (row.status() == PromotionRuleStatus.ACTIVE && !mayChangeStatus) {
            throw SaleError.PROMOTION_ACTIVATION_FORBIDDEN.exception();
        }
    }

    private static void requireOrdinary(PromotionRuleRow row) {
        if (row.ruleType() != PromotionRuleType.PRODUCT_GIFT) {
            throw SaleError.PROMOTION_DEFAULT_ENTRY_REQUIRED.exception();
        }
    }

    private static void requireUpdated(int changed) {
        if (changed != 1) {
            throw staleVersion();
        }
    }

    private static BizException staleVersion() {
        return SaleError.PROMOTION_VERSION_CONFLICT.exception();
    }

    private static PromotionRule view(PromotionRuleRow row, List<PromotionLineRow> lines, boolean ordered) {
        return new PromotionRule(row.name(), row.ruleNo(), item(lines, CONDITION), row.minOrderAmount(), item(lines, GIFT),
                row.status(), row.ruleType(), row.version(),
                row.activatedTime() == null ? null : row.activatedTime().toInstant(ZoneOffset.UTC), ordered);
    }

    private static PromotionItem item(List<PromotionLineRow> lines, String role) {
        return lines.stream().filter(line -> role.equals(line.itemRole()))
                .map(line -> new PromotionItem(line.skuCode(), line.productName(), line.quantity(), line.unitMode(),
                        line.baseUnit(), line.packQty(), line.available(), line.conditionListed()))
                .findFirst().orElse(null);
    }

    private <T> Mutation<T> write(long actorId, String action, String key, Class<T> type, Supplier<T> operation,
                                  Object... arguments) {
        if (key == null || !REQUEST_KEY.matcher(key).matches()) {
            throw SaleError.PROMOTION_REQUEST_KEY_INVALID.field("Idempotency-Key");
        }
        String hash = writeDigest(arguments);
        mapper.claimRequest(ids.nextId(), actorId, action, key, hash);
        var saved = mapper.readRequest(actorId, action, key);
        if (saved == null || (!hash.equals(saved.requestHash()) && !matchesAlternateNumber(saved.requestHash(), arguments))) {
            throw SaleError.PROMOTION_REQUEST_KEY_REUSED.exception();
        }
        if (saved.resultJson() != null) {
            return new Mutation<>(resultMapper.readValue(saved.resultJson(), type), true);
        }
        T result = operation.get();
        if (mapper.completeRequest(actorId, action, key, resultMapper.writeValueAsString(result)) != 1) {
            throw new IllegalStateException("促销写入请求的幂等结果未保存");
        }
        return new Mutation<>(result, false);
    }

    private boolean matchesAlternateNumber(String requestHash, Object[] arguments) {
        // 按规则编号执行的编辑、删除和生效操作均以编号作为首个幂等参数。
        if (!(arguments[0] instanceof String ruleNo)) {
            return false;
        }
        String alternate = mapper.alternateNumber(ruleNo);
        if (alternate == null) {
            return false;
        }
        Object[] previous = arguments.clone();
        previous[0] = alternate;
        return requestHash.equals(writeDigest(previous));
    }

    private String writeDigest(Object[] arguments) {
        return digest(resultMapper.writeValueAsBytes(Arrays.asList(arguments)));
    }

    private static String digest(byte[] value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 unavailable", unavailable);
        }
    }

    private static PromotionEdit normalize(PromotionEdit edit) {
        BigDecimal amount = normalizeOptionalAmount(edit.minOrderAmount());
        if (amount == null) {
            throw SaleError.PROMOTION_THRESHOLD_REQUIRED.field("minOrderAmount");
        }
        return new PromotionEdit(clean(edit.name(), 120, "name", "规则名称"),
                normalizeItem(edit.condition(), "condition"), amount, normalizeItem(edit.gift(), "gift"));
    }

    private static PromotionItemInput normalizeOptionalItem(PromotionItemInput item) {
        return item == null ? null : normalizeItem(item, "gift");
    }

    private static PromotionItemInput normalizeItem(PromotionItemInput item, String field) {
        String code = item == null ? null : clean(item.skuCode(), 64, field + ".skuCode", "规格编码");
        if (code == null || item.quantity() < 1 || item.unitMode() == null) {
            throw SaleError.PROMOTION_ITEM_INVALID.field(field);
        }
        return new PromotionItemInput(code, item.quantity(), item.unitMode());
    }

    private static BigDecimal normalizeOptionalAmount(BigDecimal value) {
        if (value == null) {
            return null;
        }
        var normalized = value.stripTrailingZeros();
        if (normalized.signum() < 0 || normalized.scale() > 4 || (long) normalized.precision() - normalized.scale() > 17) {
            throw SaleError.PROMOTION_THRESHOLD_INVALID.field("minOrderAmount");
        }
        return normalized;
    }

    private static BigDecimal positiveDefault(BigDecimal minimum) {
        if (minimum == null || minimum.signum() <= 0) {
            throw SaleError.PROMOTION_DEFAULT_THRESHOLD_INVALID.field("minOrderAmount");
        }
        return minimum;
    }

    private static String clean(String value, int maxLength, String field, String label) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String cleaned = value.strip();
        if (cleaned.length() > maxLength) {
            var reason = SaleError.PROMOTION_TEXT_TOO_LONG;
            throw reason.field(field, reason.detail().formatted(label, maxLength));
        }
        return cleaned;
    }
}
