package com.rigour.mall.usecase.aftersale;

import com.rigour.mall.trade.api.TradeOrderAdministration;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 财务补偿适配器。混合退货的实购先收齐时，复用公共售后对每一条实购的核收和实际入库复核。 */
@Service
class FinancePurchasePosting {
    private final TradeOrderAdministration orders;
    private final AfterSaleData data;
    private final AfterSaleFulfillment fulfillment;

    FinancePurchasePosting(TradeOrderAdministration orders, AfterSaleData data, AfterSaleFulfillment fulfillment) {
        this.orders = orders;
        this.data = data;
        this.fulfillment = fulfillment;
    }

    /** 返回 false 表示应走原整单流程。此处不操作库存，不更改售后明细或结案状态。 */
    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
    public boolean postMixed(String orderNo, String afterSaleNo) {
        if (orders.lockOrder(orderNo) == null) throw AfterSaleAccess.missing();
        var batch = data.load(List.of(orderNo));
        var items = batch.items().stream().filter(i -> afterSaleNo.equals(i.no())).toList();
        if (items.stream().noneMatch(i -> "GIFT".equals(i.kind()) && !"DONE".equals(i.progress()))) return false;
        var sales = items.stream().filter(i -> "SALE".equals(i.kind())).toList();
        if (!sales.isEmpty() && "RETURN_REFUND".equals(sales.getFirst().type()) && fulfillment.fulfilled(sales, batch)) {
            fulfillment.settle(orderNo, afterSaleNo);
        }
        return true;
    }
}
