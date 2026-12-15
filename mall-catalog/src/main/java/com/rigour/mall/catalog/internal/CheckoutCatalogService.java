package com.rigour.mall.catalog.internal;

import com.rigour.mall.catalog.api.CheckoutCatalog;
import com.rigour.mall.catalog.api.checkout.CheckoutCashDiscountRule;
import com.rigour.mall.catalog.api.checkout.CheckoutGiftRule;
import com.rigour.mall.catalog.api.checkout.CheckoutOffer;
import com.rigour.mall.catalog.api.checkout.CheckoutPromotionItem;
import com.rigour.mall.catalog.api.promotion.PromotionRuleType;
import com.rigour.mall.catalog.internal.model.CheckoutGiftRuleHead;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 为上层结算流程读取商品事实，提交时把并发保护保持到调用方事务结束。 */
@Service
final class CheckoutCatalogService implements CheckoutCatalog {
    private final CheckoutCatalogMapper mapper;

    CheckoutCatalogService(CheckoutCatalogMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public List<CheckoutOffer> offers(List<String> offerIds, boolean lock) {
        requireWriteTransaction(lock);
        return offerIds.isEmpty() ? List.of() : List.copyOf(mapper.offers(offerIds, lock));
    }

    @Override
    public List<CheckoutGiftRule> giftRules(List<String> skuCodes, LocalDateTime nowUtc, boolean lock) {
        requireWriteTransaction(lock);
        var heads = mapper.giftHeads(skuCodes, nowUtc, lock);
        if (heads.isEmpty()) {
            return List.of();
        }
        var conditionByRule = new HashMap<String, CheckoutPromotionItem>();
        var giftByRule = new HashMap<String, CheckoutPromotionItem>();
        var ruleNos = heads.stream().map(CheckoutGiftRuleHead::ruleNo).toList();
        for (var row : mapper.giftItems(ruleNos, lock)) {
            var items = row.itemRole().equals("GIFT") ? giftByRule : conditionByRule;
            items.put(row.ruleNo(), row.item());
        }
        var rules = new ArrayList<CheckoutGiftRule>(heads.size());
        for (var head : heads) {
            var gift = giftByRule.get(head.ruleNo());
            boolean hasCondition = head.ruleType() == PromotionRuleType.PRODUCT_GIFT;
            var condition = hasCondition ? conditionByRule.get(head.ruleNo()) : null;
            if (gift != null && (!hasCondition || condition != null)) {
                rules.add(new CheckoutGiftRule(head.ruleId(), head.ruleNo(), head.ruleName(), head.ruleType(),
                        head.minOrderAmount(), head.version(), condition, gift));
            }
        }
        return List.copyOf(rules);
    }

    @Override
    public List<CheckoutCashDiscountRule> cashDiscountRules(String provinceCode, String cityCode, LocalDateTime nowUtc, boolean lock) {
        requireWriteTransaction(lock);
        return List.copyOf(mapper.cashDiscountRules(provinceCode, cityCode, nowUtc, lock));
    }

    private static void requireWriteTransaction(boolean lock) {
        if (lock && (!TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isCurrentTransactionReadOnly())) {
            throw new IllegalStateException("商品结算加锁必须在订单提交写事务内执行");
        }
    }
}
