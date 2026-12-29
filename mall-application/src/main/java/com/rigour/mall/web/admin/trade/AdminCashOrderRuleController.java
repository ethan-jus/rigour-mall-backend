package com.rigour.mall.web.admin.trade;

import com.rigour.mall.catalog.api.cash.CashOrderRule;
import com.rigour.mall.catalog.api.cash.CashOrderRulePage;
import com.rigour.mall.catalog.api.cash.CashOrderRules;
import com.rigour.mall.config.OrderRequestLogFilter;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.supply.api.WarehouseDirectory;
import com.rigour.mall.supply.api.WarehouseDirectory.Region;
import com.rigour.mall.trade.api.TradeError;
import com.rigour.mall.usecase.trade.AdminOrderPermissions;
import com.rigour.mall.usecase.trade.ManageCashOrderRules;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/v1/trade/order-cash-discount-rules")
@PreAuthorize("hasAuthority('orders') and hasAuthority('orders.cashRules')")
@Tag(name = "后台现金折扣周期")
class AdminCashOrderRuleController {
    private static final Logger LOG = LoggerFactory.getLogger(AdminCashOrderRuleController.class);
    private final CashOrderRules rules;
    private final ManageCashOrderRules manage;
    private final WarehouseDirectory regions;

    AdminCashOrderRuleController(CashOrderRules rules, ManageCashOrderRules manage, WarehouseDirectory regions) {
        this.rules = rules;
        this.manage = manage;
        this.regions = regions;
    }

    @Operation(operationId = "orderCashRuleList", summary = "现金折扣周期规则列表",
            description = "按名称和启用开关筛选。已生效数 activeCount 统计筛选后所有页中 enabled 为 true 的规则，"
                    + "包括未开始和已过期的规则。销售改价另行校验有效期、授权范围及订单条件。")
    @GetMapping
    CashOrderRulePage list(@RequestAttribute Actor actor, @RequestParam(required = false) String name,
                           @RequestParam(required = false) Boolean enabled, @RequestParam(defaultValue = "1") int page,
                           @RequestParam(defaultValue = "20") int size, HttpServletRequest request) {
        AdminOrderPermissions.require(actor, AdminOrderPermissions.CASH_RULES);
        var response = rules.list(name, enabled, page, size);
        OrderRequestLogFilter.result(request, Map.of("total", response.total(), "activeCount", response.activeCount()));
        return response;
    }

    @Operation(operationId = "orderCashRuleRegions", summary = "现金折扣适用地区查询")
    @GetMapping("/regions")
    List<CashRuleRegion> regions(@RequestAttribute Actor actor, HttpServletRequest request) {
        AdminOrderPermissions.require(actor, AdminOrderPermissions.CASH_RULES);
        var all = regions.regions();
        var cities = all.stream().filter(row -> row.level() == 2).collect(Collectors.groupingBy(Region::parentCode));
        var provinces = all.stream().filter(row -> row.level() == 1).map(row -> new CashRuleRegion(row.code(), row.name(),
                cities.getOrDefault(row.code(), List.of()).stream().map(city -> new CashRuleCity(city.code(), city.name()))
                        .toList())).toList();
        OrderRequestLogFilter.result(request, Map.of("provinceCount", provinces.size()));
        return provinces;
    }

    @Operation(operationId = "orderCashRuleDetail", summary = "现金折扣周期规则详情")
    @GetMapping("/{ruleId}")
    CashOrderRule detail(@RequestAttribute Actor actor, @PathVariable long ruleId, HttpServletRequest request) {
        AdminOrderPermissions.require(actor, AdminOrderPermissions.CASH_RULES);
        return record(request, rules.find(checkPositive(ruleId, "ruleId")));
    }

    @Operation(operationId = "orderCashRuleCreate", summary = "现金折扣周期规则新增")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    CashOrderRule create(@RequestAttribute Actor actor, @RequestHeader("Idempotency-Key") String key,
                         @Valid @RequestBody CashOrderRuleRequest body, HttpServletRequest request) {
        body.checkFields(TradeError.CASH_RULE_FIELD_FORBIDDEN);
        recordInput(body);
        return record(request, manage.create(actor, key, body.draft()));
    }

    @Operation(operationId = "orderCashRuleUpdate", summary = "现金折扣周期规则变更")
    @PutMapping("/{ruleId}")
    CashOrderRule update(@RequestAttribute Actor actor, @PathVariable long ruleId, @RequestHeader("Idempotency-Key") String key,
                         @Valid @RequestBody CashOrderRuleRequest body, HttpServletRequest request) {
        body.checkFields(TradeError.CASH_RULE_FIELD_FORBIDDEN);
        if (body.version == null) {
            throw TradeError.CASH_RULE_VERSION_REQUIRED.field("version");
        }
        recordInput(body);
        return record(request, manage.update(actor, checkPositive(ruleId, "ruleId"), body.version, key, body.draft()));
    }

    @Operation(operationId = "orderCashRuleTransition", summary = "现金折扣周期规则启停")
    @PatchMapping("/{ruleId}/status")
    CashOrderRule status(@RequestAttribute Actor actor, @PathVariable long ruleId, @RequestHeader("Idempotency-Key") String key,
                         @Valid @RequestBody CashOrderRuleStatusRequest body, HttpServletRequest request) {
        LOG.info("现金规则状态入参 traceId={} ruleId={} version={} enabled={}",
                MDC.get("orderTraceId"), ruleId, body.version(), body.enabled());
        return record(request, manage.status(actor, checkPositive(ruleId, "ruleId"), body.version(), body.enabled(), key));
    }

    @Operation(operationId = "orderCashRuleDelete", summary = "现金折扣周期规则删除",
            description = "仅已停用的规则允许删除。")
    @DeleteMapping("/{ruleId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@RequestAttribute Actor actor, @PathVariable long ruleId, @RequestParam long version,
                @RequestHeader("Idempotency-Key") String key, HttpServletRequest request) {
        manage.delete(actor, checkPositive(ruleId, "ruleId"), checkPositive(version, "version"), key);
        OrderRequestLogFilter.result(request, Map.of("ruleId", Long.toString(ruleId), "version", version, "deleted", true));
    }

    private static void recordInput(CashOrderRuleRequest body) {
        LOG.info("现金规则入参 traceId={} version={} enabled={} provinceCount={} cityCount={}"
                        + " salesMinRateBps={} salesMaxRateBps={} minOrderAmount={} validFrom={} validTo={}",
                MDC.get("orderTraceId"), body.version, body.enabled, body.provinceCodes == null ? 0 : body.provinceCodes.size(),
                body.cityCodes == null ? 0 : body.cityCodes.size(),
                body.salesMinRateBps, body.salesMaxRateBps, body.minOrderAmount, body.validFrom, body.validTo);
    }

    private static CashOrderRule record(HttpServletRequest request, CashOrderRule response) {
        OrderRequestLogFilter.result(request, Map.of("ruleId", response.id(), "version", response.version(),
                "enabled", response.enabled(), "provinceCount", response.provinceCodes().size(),
                "cityCount", response.cityCodes().size(), "salesMinRateBps", String.valueOf(response.salesMinRateBps()),
                "salesMaxRateBps", String.valueOf(response.salesMaxRateBps())));
        return response;
    }

    private static long checkPositive(long value, String field) {
        if (value <= 0) {
            throw ("ruleId".equals(field)
                    ? TradeError.CASH_RULE_ID_INVALID : TradeError.CASH_RULE_VERSION_INVALID).field(field);
        }
        return value;
    }
}
