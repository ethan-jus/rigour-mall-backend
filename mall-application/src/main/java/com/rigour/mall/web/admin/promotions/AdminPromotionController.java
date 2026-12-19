package com.rigour.mall.web.admin.promotions;

import com.rigour.mall.catalog.api.promotion.PromotionFilters;
import com.rigour.mall.catalog.api.promotion.PromotionRule;
import com.rigour.mall.catalog.api.promotion.PromotionRuleStatus;
import com.rigour.mall.catalog.api.promotion.PromotionRuleType;
import com.rigour.mall.config.CatalogRequestLogFilter;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.identity.api.StaffPlatform.Scope;
import com.rigour.mall.usecase.catalog.ManagePromotions;
import com.rigour.mall.web.admin.promotions.dto.PromotionAction;
import com.rigour.mall.web.admin.promotions.dto.PromotionCreateRequest;
import com.rigour.mall.web.admin.promotions.dto.PromotionDefaultRequest;
import com.rigour.mall.web.admin.promotions.dto.PromotionItemRequest;
import com.rigour.mall.web.admin.promotions.dto.PromotionPageResponse;
import com.rigour.mall.web.admin.promotions.dto.PromotionRuleResponse;
import com.rigour.mall.web.admin.promotions.dto.PromotionSavedResponse;
import com.rigour.mall.web.admin.promotions.dto.PromotionStatusRequest;
import com.rigour.mall.web.admin.promotions.dto.PromotionUpdateRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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

@Tag(name = "后台在售商品买赠管理")
@RestController
@RequestMapping("/api/admin/v1/promotions")
@PreAuthorize("hasAuthority('onSale') and hasAuthority('onSale.promotions')")
public class AdminPromotionController {
    private static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    private static final Pattern LOG_CODE = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,63}");

    private final ManagePromotions manage;

    AdminPromotionController(ManagePromotions manage) {
        this.manage = manage;
    }

    @Operation(operationId = "catalogAdminListPromotionRules", summary = "买赠活动列表",
            description = "分页查询普通商品买赠规则，同时返回渠道默认满额赠配置及已生效规则数量。")
    @GetMapping("/rules")
    PromotionPageResponse list(
            @RequestAttribute Actor actor,
            @Parameter(description = "匹配规则名称或编号") @RequestParam(required = false) String keyword,
            @Parameter(description = "按当前生效状态查询") @RequestParam(required = false) PromotionRuleStatus status,
            @Parameter(description = "从 1 开始的页码") @RequestParam(defaultValue = "1") int page,
            @Parameter(description = "每页 1 至 100 条") @RequestParam(defaultValue = "20") int size) {
        var result = manage.list(actor, new PromotionFilters(keyword, status, page, size));
        return new PromotionPageResponse(
                result.defaultPromotion() == null ? null : response(actor, result.defaultPromotion()),
                result.items().stream().map(rule -> response(actor, rule)).toList(),
                result.total(), result.activeCount(), result.page(), result.size());
    }

    @Operation(operationId = "catalogAdminCreatePromotionRule", summary = "商品买赠规则新增",
            description = "保存一条未生效的买赠规则，条件和赠品均按所选 SKU 和单位配置。")
    @PostMapping("/rules")
    @ResponseStatus(HttpStatus.CREATED)
    PromotionSavedResponse create(@RequestAttribute Actor actor, @RequestHeader(IDEMPOTENCY_KEY) String requestKey,
                                  @Valid @RequestBody PromotionCreateRequest input, HttpServletRequest request) {
        log(request, null, null, input.minOrderAmount(), input.condition(), input.gift());
        return PromotionSavedResponse.from(manage.create(actor, input.edit(), requestKey));
    }

    @Operation(operationId = "catalogAdminGetPromotionRule", summary = "买赠活动详情",
            description = "按业务编号查询规则、当前版本和当前操作者允许的动作。")
    @GetMapping("/rules/{ruleNo}")
    PromotionRuleResponse detail(@RequestAttribute Actor actor, @PathVariable String ruleNo) {
        return response(actor, manage.detail(actor, requireNumber(ruleNo)));
    }

    @Operation(operationId = "catalogAdminUpdatePromotionRule", summary = "商品买赠规则变更",
            description = "按查询取得的规则版本更新普通买赠规则。")
    @PutMapping("/rules/{ruleNo}")
    PromotionSavedResponse update(@RequestAttribute Actor actor, @PathVariable String ruleNo,
                                  @RequestHeader(IDEMPOTENCY_KEY) String requestKey,
                                  @Valid @RequestBody PromotionUpdateRequest input, HttpServletRequest request) {
        log(request, input.version(), null, input.minOrderAmount(), input.condition(), input.gift());
        return PromotionSavedResponse.from(manage.update(actor, requireNumber(ruleNo), input.version(), input.edit(), requestKey));
    }

    @Operation(operationId = "catalogAdminDeletePromotionRule", summary = "买赠活动删除",
            description = "仅允许按当前版本删除从未生效的普通买赠规则。仅未曾生效的规则允许删除。")
    @DeleteMapping("/rules/{ruleNo}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@RequestAttribute Actor actor, @PathVariable String ruleNo,
                @RequestHeader(IDEMPOTENCY_KEY) String requestKey,
                @Parameter(description = "最近查询的规则版本") @RequestParam long version,
                HttpServletRequest request) {
        if (version < 1) {
            throw BizException.badRequest("version", "促销规则版本无效，请刷新后重试");
        }
        CatalogRequestLogFilter.recordWriteDetails(request, Map.of("version", version), null, null);
        manage.delete(actor, requireNumber(ruleNo), version, requestKey);
    }

    @Operation(operationId = "catalogAdminSaveDefaultPromotion", summary = "默认满额赠配置",
            description = "维护当前渠道唯一默认配置。开启并保存后，需要通过状态接口生效。")
    @PutMapping("/default")
    ResponseEntity<PromotionSavedResponse> saveDefault(
            @RequestAttribute Actor actor, @RequestHeader(IDEMPOTENCY_KEY) String requestKey,
            @Valid @RequestBody PromotionDefaultRequest input, HttpServletRequest request) {
        log(request, input.version(), input.enabled(), input.minOrderAmount(), null, input.gift());
        var saved = manage.saveDefault(actor, input.version(), input.edit(), requestKey);
        return saved == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(PromotionSavedResponse.from(saved));
    }

    @Operation(operationId = "catalogAdminChangePromotionState", summary = "买赠活动生效状态变更",
            description = "按当前版本切换普通买赠或默认满额赠状态，返回最新规则。")
    @PatchMapping("/rules/{ruleNo}/status")
    PromotionRuleResponse changeStatus(@RequestAttribute Actor actor, @PathVariable String ruleNo,
                                       @RequestHeader(IDEMPOTENCY_KEY) String requestKey,
                                       @Valid @RequestBody PromotionStatusRequest input, HttpServletRequest request) {
        CatalogRequestLogFilter.recordWriteDetails(request, Map.of("active", input.active(), "version", input.version()),
                null, null);
        return response(actor, manage.changeStatus(actor, requireNumber(ruleNo), input.version(), input.active(), requestKey));
    }

    private static String requireNumber(String ruleNo) {
        if (ruleNo.isBlank() || ruleNo.length() > 64) {
            throw BizException.badRequest("ruleNo", "促销规则编号无效，请从列表重新选择");
        }
        return ruleNo;
    }

    private static PromotionRuleResponse response(Actor actor, PromotionRule rule) {
        boolean isDefault = rule.ruleType() == PromotionRuleType.DEFAULT_GIFT;
        boolean enabled = !isDefault || rule.status() != PromotionRuleStatus.DISABLED;
        var permissions = actor.access().permissions();
        var actions = new ArrayList<PromotionAction>();
        boolean mayChangeStatus = permissions.get(ManagePromotions.STATUS) == Scope.ALL;
        if (permissions.get(ManagePromotions.EDIT) == Scope.ALL
                && (rule.status() != PromotionRuleStatus.ACTIVE || mayChangeStatus)) {
            if (enabled) {
                actions.add(PromotionAction.EDIT);
            }
            if (isDefault) {
                actions.add(enabled ? PromotionAction.DISABLE_DEFAULT : PromotionAction.ENABLE_DEFAULT);
            }
        }
        if (enabled && mayChangeStatus) {
            actions.add(rule.status() == PromotionRuleStatus.ACTIVE
                    ? PromotionAction.DEACTIVATE : PromotionAction.ACTIVATE);
        }
        if (!isDefault && rule.activatedAt() == null && !Boolean.TRUE.equals(rule.orderedDraft())
                && permissions.get(ManagePromotions.DELETE) == Scope.ALL) {
            actions.add(PromotionAction.DELETE);
        }
        return new PromotionRuleResponse(rule.name(), rule.ruleNo(), rule.condition(), rule.minOrderAmount(), rule.gift(),
                rule.status(), actions, enabled, rule.ruleType(), rule.version(), rule.activatedAt());
    }

    private static void log(HttpServletRequest request, Long version, Boolean enabled, BigDecimal minimum,
                            PromotionItemRequest condition, PromotionItemRequest gift) {
        var details = new LinkedHashMap<String, Object>();
        if (version != null) {
            details.put("version", version);
        }
        if (enabled != null) {
            details.put("enabled", enabled);
        }
        if (minimum != null) {
            details.put("minOrderAmount", minimum);
        }
        logItem(details, "condition", condition);
        logItem(details, "gift", gift);
        CatalogRequestLogFilter.recordWriteDetails(request, details, null, null);
    }

    private static void logItem(Map<String, Object> details, String role, PromotionItemRequest item) {
        if (item != null) {
            if (LOG_CODE.matcher(item.skuCode()).matches()) {
                details.put(role + "SkuCode", item.skuCode());
            }
            details.put(role + "Quantity", item.quantity());
            details.put(role + "UnitMode", item.unitMode());
        }
    }
}
