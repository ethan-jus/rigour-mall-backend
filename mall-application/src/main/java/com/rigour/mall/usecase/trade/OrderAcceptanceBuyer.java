package com.rigour.mall.usecase.trade;

import com.rigour.mall.identity.api.CheckoutBuyerReads;
import com.rigour.mall.trade.api.TradeOrderAcceptances;
import org.springframework.stereotype.Component;

/** 客户主动确认时只允许仍有效的本人账号。查看俱乐部订单并不授予代签权。 */
@Component
class OrderAcceptanceBuyer implements TradeOrderAcceptances.BuyerVerification {
    private final CheckoutBuyerReads buyers;

    OrderAcceptanceBuyer(CheckoutBuyerReads buyers) {
        this.buyers = buyers;
    }

    @Override
    public boolean matches(long id, String userNo) {
        var buyer = buyers.findActiveBuyer(id);
        return buyer != null && userNo != null && userNo.equals(buyer.userNo());
    }
}
