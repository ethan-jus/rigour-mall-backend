package com.rigour.mall.usecase.trade;

import com.rigour.mall.catalog.api.cash.CashOrderRule;
import com.rigour.mall.catalog.api.cash.CashOrderRules;
import com.rigour.mall.catalog.api.cash.CashRuleDraft;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.supply.api.WarehouseDirectory;
import com.rigour.mall.supply.api.WarehouseDirectory.Region;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 现金规则运营写入的角色授权和请求幂等。 */
@Service
public class ManageCashOrderRules {
    private final CashOrderRules rules;
    private final AdminOrderIdempotency idempotency;
    private final WarehouseDirectory regions;

    ManageCashOrderRules(CashOrderRules rules, AdminOrderIdempotency idempotency, WarehouseDirectory regions) {
        this.rules = rules;
        this.idempotency = idempotency;
        this.regions = regions;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CashOrderRule create(Actor actor, String key, CashRuleDraft draft) {
        AdminOrderPermissions.require(actor, AdminOrderPermissions.CASH_RULES);
        long actorId = actor.access().id();
        return idempotency.run(actorId, "RULE_CREATE", key, draft, CashOrderRule.class, () -> {
            validateRegions(draft.provinceCodes(), draft.cityCodes());
            return rules.create(actorId, draft);
        });
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CashOrderRule update(Actor actor, long id, long version, String key, CashRuleDraft draft) {
        AdminOrderPermissions.require(actor, AdminOrderPermissions.CASH_RULES);
        long actorId = actor.access().id();
        return idempotency.run(actorId, "RULE_UPDATE", key, List.of(id, version, draft),
                CashOrderRule.class, () -> {
                    validateRegions(draft.provinceCodes(), draft.cityCodes());
                    return rules.update(actorId, id, version, draft);
                });
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CashOrderRule status(Actor actor, long id, long version, boolean enabled, String key) {
        AdminOrderPermissions.require(actor, AdminOrderPermissions.CASH_RULES);
        long actorId = actor.access().id();
        return idempotency.run(actorId, "RULE_STATUS", key, List.of(id, version, enabled), CashOrderRule.class, () -> {
            // 规则保存后省市可能已被停用。启用时再核对，停用不受区划变更影响。
            if (enabled) {
                var current = rules.find(id);
                validateRegions(current.provinceCodes(), current.cityCodes());
            }
            return rules.status(actorId, id, version, enabled);
        });
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void delete(Actor actor, long id, long version, String key) {
        AdminOrderPermissions.require(actor, AdminOrderPermissions.CASH_RULES);
        long actorId = actor.access().id();
        idempotency.run(actorId, "RULE_DELETE", key, List.of(id, version), Boolean.class, () -> {
            rules.delete(actorId, id, version);
            return true;
        });
    }

    private void validateRegions(List<String> provinceCodes, List<String> cityCodes) {
        var provinces = provinceCodes == null ? List.<String>of() : provinceCodes;
        var cities = cityCodes == null ? List.<String>of() : cityCodes;
        if (provinces.isEmpty() && cities.isEmpty()) {
            return;
        }
        // 使用同一份启用的省市主数据，确保请求中的城市实际隶属于已选省。
        var enabled = regions.regions().stream().collect(Collectors.toMap(Region::code, Function.identity()));
        for (String province : provinces) {
            var region = enabled.get(province);
            if (region == null || region.level() != 1) {
                throw BizException.badRequest("provinceCodes", "所选省份不存在或已停用，请重新选择生效地区");
            }
        }
        for (String city : cities) {
            var region = enabled.get(city);
            if (region == null || region.level() != 2 || !provinces.contains(region.parentCode())) {
                throw BizException.badRequest("cityCodes", "所选城市不可用或不属于已选省份，请重新选择生效地区");
            }
        }
    }
}
