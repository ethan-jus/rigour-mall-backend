package com.rigour.mall.usecase.trade.checkout;

import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.TradeError;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/** 报价和提交共用的购买范围，按在售编号排序。 */
public record OrderIntention(
        /** 从会员会话中取得的买家 ID。 */
        long buyerId,
        /** 俱乐部 ID；省略时由服务端按当前采购资格确定。 */
        Long clubId,
        /** 收货地址簿 ID。 */
        long addressId,
        /** 现金或账期。 */
        OrderSettlementMode settlementMode,
        /** 账期档位，现金为空。 */
        String termCode,
        /** 立即购买或购物车。 */
        CheckoutSource source,
        /** 排序且去重检查通过的销售行。 */
        List<PurchaseLine> items) {
    public OrderIntention {
        source = source == null ? CheckoutSource.DIRECT : source;
        items = items.stream().sorted(Comparator.comparing(PurchaseLine::offerId)).toList();
        if (items.stream().map(PurchaseLine::offerId).distinct().count() != items.size()) {
            throw TradeError.CHECKOUT_SKU_DUPLICATE.field("items");
        }
        if ((settlementMode == OrderSettlementMode.CREDIT) != (termCode != null)) {
            throw (settlementMode == OrderSettlementMode.CREDIT
                    ? TradeError.CHECKOUT_TERM_REQUIRED : TradeError.CASH_TERM_FORBIDDEN).field("termCode");
        }
    }

    OrderIntention withClub(Long selected) {
        return Objects.equals(selected, clubId) ? this
                : new OrderIntention(buyerId, selected, addressId, settlementMode, termCode, source, items);
    }
}
