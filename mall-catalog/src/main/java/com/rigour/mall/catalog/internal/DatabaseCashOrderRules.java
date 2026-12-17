package com.rigour.mall.catalog.internal;

import com.rigour.mall.catalog.api.cash.CashOrderRule;
import com.rigour.mall.catalog.api.cash.CashOrderRulePage;
import com.rigour.mall.catalog.api.cash.CashOrderRules;
import com.rigour.mall.catalog.api.cash.CashRuleDraft;
import com.rigour.mall.catalog.internal.model.CashOrderRuleRow;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.foundation.PageResponse;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/** 维护当前现金折扣规则并保留已有销售订单的历史引用。 */
@Service
class DatabaseCashOrderRules implements CashOrderRules {
    private static final Pattern RULE_CODE = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_-]{0,63}");
    private static final Pattern PROVINCE = Pattern.compile("[0-9]{2}0000");
    private static final Pattern CITY = Pattern.compile("[0-9]{4}00");

    private final CashOrderRuleMapper mapper;
    private final ObjectMapper json;
    private final IdGenerator ids;

    DatabaseCashOrderRules(CashOrderRuleMapper mapper, ObjectMapper json, IdGenerator ids) {
        this.mapper = mapper;
        this.json = json;
        this.ids = ids;
    }

    @Override
    @Transactional(readOnly = true)
    public CashOrderRulePage list(String name, Boolean enabled, int page, int size) {
        PageResponse.validate(page, size);
        String keyword = name == null || name.isBlank() ? null : name.strip();
        if (keyword != null && keyword.length() > 120) {
            throw BizException.badRequest("name", "现金规则名称筛选不可超过 120 字");
        }
        return new CashOrderRulePage(mapper.page(keyword, enabled, (long) (page - 1) * size, size).stream()
                .map(this::view).toList(), mapper.count(keyword, enabled), page, size,
                mapper.activeCount(keyword, enabled, utc(Instant.now())));
    }

    @Override
    public CashOrderRule find(long id) {
        return view(requireRule(id, false));
    }

    @Override
    public List<CashOrderRule> activeSalesRules(Instant now, boolean lock) {
        return mapper.activeSalesRules(utc(now), lock).stream().map(this::view).toList();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public CashOrderRule create(long actorId, CashRuleDraft draft) {
        long id = ids.nextId();
        String code = draft.ruleCode() == null || draft.ruleCode().isBlank() ? "CD" + id : draft.ruleCode().strip();
        if (!RULE_CODE.matcher(code).matches()) {
            throw BizException.badRequest("ruleCode", "规则编码须以字母或数字开头，最多 64 位，仅支持英文字母、数字、下划线和短横线");
        }
        var row = row(id, code, actorId, 1L, null, draft);
        try {
            mapper.insert(row);
        } catch (DuplicateKeyException failure) {
            throw BizException.duplicate("现金折扣规则编码已存在，请更换编码或留空自动生成");
        }
        return find(id);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public CashOrderRule update(long actorId, long id, long version, CashRuleDraft draft) {
        var before = requireRule(id, true);
        String requestedCode = draft.ruleCode() == null ? null : draft.ruleCode().strip();
        if (requestedCode != null && !requestedCode.isEmpty() && !before.ruleCode().equals(requestedCode)) {
            throw BizException.badRequest("ruleCode", "已保存的现金折扣规则编码不可修改");
        }
        requireChange(mapper.updateRule(row(id, before.ruleCode(), actorId, version, before, draft)));
        return find(id);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public CashOrderRule status(long actorId, long id, long version, boolean enabled) {
        requireRule(id, true);
        requireChange(mapper.updateStatus(actorId, id, version, enabled));
        return find(id);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void delete(long actorId, long id, long version) {
        var before = requireRule(id, true);
        if (before.enabled()) {
            throw BizException.stateConflict("请停用现金折扣规则后再删除");
        }
        requireChange(mapper.deleteRule(actorId, id, version));
    }

    private CashOrderRuleRow requireRule(long id, boolean lock) {
        var row = mapper.find(id, lock);
        if (row == null) {
            throw BizException.notFound("现金折扣规则不存在");
        }
        return row;
    }

    private CashOrderRuleRow row(long id, String code, long actorId, long version, CashOrderRuleRow before,
                                 CashRuleDraft draft) {
        // 新建默认不生效，编辑保留原状态。启停只能通过独立的状态操作完成。
        boolean enabled = before != null && before.enabled();
        Long createdBy = before == null ? Long.valueOf(actorId) : before.createdBy();
        var provinces = draft.provinceCodes() == null ? List.<String>of() : draft.provinceCodes();
        if (provinces.size() > 34 || provinces.stream().anyMatch(p -> p == null || !PROVINCE.matcher(p).matches())
                || provinces.stream().distinct().count() != provinces.size()) {
            throw BizException.badRequest("provinceCodes", "收货省份必须是互不重复的六位省级区划编码");
        }
        var cities = draft.cityCodes() == null ? List.<String>of() : draft.cityCodes();
        if (cities.size() > 400 || cities.stream().distinct().count() != cities.size()
                || cities.stream().anyMatch(city -> city == null || !CITY.matcher(city).matches()
                    || PROVINCE.matcher(city).matches() || !provinces.contains(city.substring(0, 2) + "0000"))) {
            throw BizException.badRequest("cityCodes", "收货城市必须是已选省份下互不重复的市级区划编码");
        }
        Integer min = draft.salesMinRateBps();
        Integer max = draft.salesMaxRateBps();
        if ((min == null) != (max == null)) {
            throw BizException.badRequest(min == null ? "salesMinRateBps" : "salesMaxRateBps", "最低和最高折扣必须同时填写");
        }
        if (min != null) {
            if (min < 1000 || min > 10000 || min % 100 != 0) {
                throw BizException.badRequest("salesMinRateBps", "最低折扣须在 1 至 10 折之间，最多保留一位小数");
            }
            if (max < 1000 || max > 10000 || max % 100 != 0) {
                throw BizException.badRequest("salesMaxRateBps", "最高折扣须在 1 至 10 折之间，最多保留一位小数");
            }
            if (min > max) {
                throw BizException.badRequest("salesMaxRateBps", "最高折扣不能低于最低折扣");
            }
        }
        // 旧规则允许零门槛或长期有效；新设销售权限须明确门槛和期限。
        if (min != null && draft.minOrderAmount().signum() == 0
                && (before == null || before.minOrderAmount().signum() != 0)) {
            throw BizException.badRequest("minOrderAmount", "销售折扣最低消费金额必须大于零");
        }
        if (min != null && draft.validTo() == null && (before == null || before.validTo() != null)) {
            throw BizException.badRequest("validTo", "请填写销售折扣结束时间");
        }
        if (draft.validTo() != null && !draft.validTo().isAfter(draft.validFrom())) {
            throw BizException.badRequest("validTo", "折扣结束时间必须晚于开始时间");
        }
        return new CashOrderRuleRow(id, code, draft.ruleName().strip(), json.writeValueAsString(provinces),
                json.writeValueAsString(cities),
                draft.minOrderAmount(), BigDecimal.valueOf(draft.discountRateBps(), 4), min, max,
                utc(draft.validFrom()), utc(draft.validTo()), enabled, version, createdBy, actorId);
    }

    private CashOrderRule view(CashOrderRuleRow row) {
        var provinces = row.provinceCodesJson() == null ? List.<String>of()
                : List.of(json.readValue(row.provinceCodesJson(), String[].class));
        var cities = row.cityCodesJson() == null ? List.<String>of() : List.of(json.readValue(row.cityCodesJson(), String[].class));
        return new CashOrderRule(row.id().toString(), row.ruleCode(), row.name(), provinces, cities, row.minOrderAmount(),
                row.discountRate().movePointRight(4).intValueExact(), row.salesMinRateBps(), row.salesMaxRateBps(),
                instant(row.validFrom()), instant(row.validTo()), row.enabled(), row.version());
    }

    private static LocalDateTime utc(Instant instant) {
        return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static Instant instant(LocalDateTime utc) {
        return utc == null ? null : utc.toInstant(ZoneOffset.UTC);
    }

    private static void requireChange(int affected) {
        if (affected != 1) {
            throw BizException.versionConflict("现金折扣规则已变化，请刷新");
        }
    }
}
