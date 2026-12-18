package com.rigour.mall.customer.internal;

import com.rigour.mall.customer.api.ClubDirectory.ClubLevelRuleItem;
import com.rigour.mall.foundation.IdGenerator;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 03 按列表已购金额对账。仅在新增成交达到更高门槛时升级，不反复覆盖人工调级。 */
@Service
class ClubLevelProgress {
    record Purchase(long id, long version, String levelCode, BigDecimal previousAmount, BigDecimal amount) {}

    private final ClubMapper mapper;
    private final IdGenerator ids;

    ClubLevelProgress(ClubMapper mapper, IdGenerator ids) {
        this.mapper = mapper;
        this.ids = ids;
    }

    @Scheduled(initialDelay = 60000, fixedDelay = 60000)
    @Transactional
    public void reconcile() {
        var purchases = mapper.changedPurchases();
        if (purchases.isEmpty()) return;
        var rules = mapper.lockEffectiveRules();
        for (var purchase : purchases) {
            var next = promotion(purchase, rules);
            String code = next == null ? purchase.levelCode() : next.levelCode();
            // 多实例并发或刚刚有人编辑时，由下轮重新读取最新版本。
            if (mapper.updateProgress(purchase, code) == 1 && next != null) {
                mapper.recordPromotion(ids.nextId(), purchase, next);
            }
        }
    }

    static ClubLevelRuleItem promotion(Purchase purchase, List<ClubLevelRuleItem> rules) {
        if (purchase.amount().compareTo(purchase.previousAmount()) <= 0) return null;
        var current = rules.stream().filter(r -> r.levelCode().equals(purchase.levelCode())).findFirst();
        // 已撤下的自定义层级没有可比较的门槛，保留现有等级。
        if (current.isEmpty() && !"NORMAL".equals(purchase.levelCode())) return null;
        return rules.stream()
                .filter(r -> r.minCompletedAmount().compareTo(purchase.amount()) <= 0)
                .filter(r -> current.isEmpty() || r.minCompletedAmount().compareTo(current.get().minCompletedAmount()) > 0)
                .max(Comparator.comparing(ClubLevelRuleItem::minCompletedAmount))
                .orElse(null);
    }
}
