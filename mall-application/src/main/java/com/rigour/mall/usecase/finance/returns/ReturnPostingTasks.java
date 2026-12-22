package com.rigour.mall.usecase.finance.returns;

import static com.rigour.mall.usecase.finance.returns.ReturnSettlement.require;

import com.rigour.mall.aftersale.api.AfterSaleCases;
import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.OrderReturns;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.usecase.aftersale.AfterSaleForms;
import com.rigour.mall.usecase.trade.AdminOrderIdempotency.OrderOperation;
import java.util.HashMap;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 与原单锁、登记售后和核收共用事务，异常时释放本次占用及请求键。 */
@Component
public class ReturnPostingTasks {
    private final AfterSaleCases cases;
    private final OrderReturns accounts;
    private final SalesReturns sales;
    private final IdGenerator ids;

    ReturnPostingTasks(AfterSaleCases cases, OrderReturns accounts, SalesReturns sales, IdGenerator ids) {
        this.cases = cases;
        this.accounts = accounts;
        this.sales = sales;
        this.ids = ids;
    }

    /** 混合申请的实购先收齐。仅通知财务复核，不能据此认定已入库或擅自完成售后。 */
    public record PurchasedReceived(String orderNo, String afterSaleNo) {}

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public PurchasedReceived record(OrderOperation operation) {
        if (!(operation.result() instanceof AfterSaleForms.Result result)) return null;
        var no = result.afterSaleNo();
        var items = cases.items(java.util.List.of(operation.orderNo())).stream()
                .filter(item -> no.equals(item.no())).toList();
        require(!items.isEmpty(), FinanceError.RETURN_DETAIL_MISSING);
        if (!"RETURN_REFUND".equals(items.getFirst().type())) return null;
        if ("AF_APPLY_STAFF".equals(operation.action())) {
            var selected = new HashMap<Long, Integer>();
            items.stream().filter(i -> "SALE".equals(i.kind()))
                    .forEach(i -> selected.merge(i.sourceId(), i.applied(), Math::addExact));
            require(!selected.isEmpty(), FinanceError.RETURN_PURCHASE_REQUIRED);
            sales.quote(operation.orderNo(), selected, false);
        } else if ("AF_WAREHOUSE_CHECK_STAFF".equals(operation.action())) {
            var sales = items.stream().filter(i -> "SALE".equals(i.kind())).toList();
            if (sales.isEmpty() || sales.stream().anyMatch(i -> !"DONE".equals(i.progress()))) return null;
            // 后到的赠品仍由原流程核收，复用同一 SH 的待办及财务调整。
            if (items.size() != sales.size() && accounts.postingExists(operation.orderNo(), no)) return null;
            require(accounts.enqueue(ids.nextId(), operation.orderNo(), no) == 1, FinanceError.RETURN_POSTING_FAILED);
            if (items.stream().anyMatch(i -> "GIFT".equals(i.kind()) && !"DONE".equals(i.progress()))) {
                return new PurchasedReceived(operation.orderNo(), no);
            }
        }
        return null;
    }
}
