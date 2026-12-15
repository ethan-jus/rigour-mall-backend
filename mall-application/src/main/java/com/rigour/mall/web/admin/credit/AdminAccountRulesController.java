package com.rigour.mall.web.admin.credit;

import com.rigour.mall.config.OrderRequestLogFilter;
import com.rigour.mall.credit.api.AccountRuleSettings;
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
    private final AccountRuleSettings settings;

    AdminAccountRulesController(AccountRuleSettings settings) {
        this.settings = settings;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('orders')")
    @Operation(operationId = "orderAdminAccountRules", summary = "读取账期支付规则及预警分档",
            description = "账期 3 至 365 个自然日，每档名称必填且最多 40 个字符。")
    AccountSettings read(@RequestAttribute Actor actor, HttpServletRequest request) {
        ManageOrderSettings.require(actor, "orders");
        return summary(request, settings.read());
    }

    @PutMapping
    @PreAuthorize("hasAuthority('orders.accountRules')")
    @Operation(operationId = "orderAdminSaveAccountRules", summary = "保存账期支付规则及预警分档",
            description = "整组提交 A、B 两条规则。账期 3 至 365 个自然日，每档名称必填且最多 40 个字符。三档由高到低连续覆盖 0 至账期天数，颜色不可相同。")
    AccountSettings save(@RequestAttribute Actor actor, HttpServletRequest request, @RequestBody AccountSettings value) {
        long actorId = ManageOrderSettings.require(actor, "orders.accountRules");
        LOG.info("保存账期规则入参 traceId={} 操作人={} 版本={} 折数={} 默认额度={} 提前提醒天数={} 规则数={}",
                MDC.get("orderTraceId"), actorId, value.version(), value.cashDiscount(), value.accountLimit(),
                value.remindDays(), value.rules() == null ? 0 : value.rules().size());
        return summary(request, settings.save(value, actorId));
    }

    private static AccountSettings summary(HttpServletRequest request, AccountSettings value) {
        OrderRequestLogFilter.result(request, Map.of("版本", value.version(), "提前提醒天数", value.remindDays(),
                "规则", value.rules().stream().map(rule -> rule.code() + " " + rule.days() + "天").toList()));
        return value;
    }
}
