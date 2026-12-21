package com.rigour.mall.usecase.trade.checkout;

import com.rigour.mall.catalog.api.checkout.CheckoutGiftRule;
import com.rigour.mall.foundation.BizException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** 记录定价时实际采用的活动及商品箱规。历史缺失时不允许用当前活动补造交易依据。 */
public final class FrozenGiftRules {
    private FrozenGiftRules() {}

    static String snapshot(CheckoutGiftRule rule) {
        return JsonMapper.shared().writeValueAsString(rule);
    }

    public static CheckoutGiftRule read(String value) {
        try {
            return JsonMapper.shared().readValue(value, CheckoutGiftRule.class);
        } catch (JacksonException e) {
            throw BizException.stateConflict("原赠品活动快照不可读，请复核原成交凭据");
        }
    }
}
