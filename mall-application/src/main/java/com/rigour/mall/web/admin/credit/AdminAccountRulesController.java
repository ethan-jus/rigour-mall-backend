package com.rigour.mall.web.admin.credit;

import com.rigour.mall.config.OrderRequestLogFilter;
import com.rigour.mall.credit.api.PaymentTerms;
import com.rigour.mall.usecase.trade.PaymentSettings;
import com.rigour.mall.credit.api.AccountSettings;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.usecase.trade.ManageOrderSettings;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 后台列表与配置弹窗共享的账期规则。 */
@RestController
@Tag(name = "订单账期预警")
@RequestMapping("/api/admin/v1/credit/account-rules")
public class AdminAccountRulesController {
    private static final Logger LOG = LoggerFactory.getLogger(AdminAccountRulesController.class);
    private final PaymentTerms terms;
    private final PaymentSettings settings;

    AdminAccountRulesController(PaymentTerms terms, PaymentSettings settings) {
        this.terms = terms;
        this.settings = settings;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('orders')")
    @Operation(operationId = "orderAdminAccountRules", summary = "订单支付方式与账期配置查询")
    AccountSettings read(@RequestAttribute Actor actor, HttpServletRequest request) {
        ManageOrderSettings.require(actor, "orders");
        return summary(request, terms.read());
    }

    @PutMapping
    @PreAuthorize("hasAuthority('orders.accountRules')")
    @Operation(operationId = "orderAdminSaveAccountRules", summary = "订单支付方式与账期配置变更",
            description = "新信用档位省略termCode，后端分配编号及模板。缺席档位退役。现金0天，货到付款及信用档1至30天。"
                    + "基础现金开关、折数、默认新开额度、提醒天数一并保存。配置不改已有授信、历史成交价或到期日。")
    AccountSettings save(@RequestAttribute Actor actor, HttpServletRequest request, @RequestBody PaymentTerms.Change value) {
        long id = ManageOrderSettings.require(actor, "orders.accountRules");
        LOG.info("保存支付账期入参 traceId={} 操作人={} 版本={} 档位={}", MDC.get("orderTraceId"), id, value.version(),
                value.modes() == null ? null : value.modes().stream().limit(32).filter(java.util.Objects::nonNull)
                        .map(m -> m.termCode() + "/" + m.days() + "/" + m.enabled() + "/" + m.preferred()).toList());
        return summary(request, settings.save(value, id));
    }

    @PutMapping("/risk")
    @PreAuthorize("hasAuthority('orders.accountRules')")
    @Operation(operationId = "orderAdminSaveCreditRisk", summary = "账期风控参数配置",
            description = "1 ≤ 第一阶段 < 第二阶段 < 90。逾期90天仅人工评估，不改变合同期限。内部风控阈值独立保存，不作为商城支付档位。")
    AccountSettings risk(@RequestAttribute Actor actor, HttpServletRequest request, @RequestBody PaymentTerms.RiskChange value) {
        long id = ManageOrderSettings.require(actor, "orders.accountRules");
        LOG.info("保存内部风控入参 traceId={} 操作人={} 参数={}", MDC.get("orderTraceId"), id, value);
        return summary(request, settings.risk(value, id));
    }

    private static AccountSettings summary(HttpServletRequest request, AccountSettings value) {
        OrderRequestLogFilter.result(request, Map.of("版本", value.version(), "默认档位", value.defaultTermCode(),
                "风控", value.risk(), "支付档位", value.modes().stream()
                        .map(m -> m.termCode() + "/" + m.days() + "/" + m.enabled()).toList()));
        return value;
    }
}
