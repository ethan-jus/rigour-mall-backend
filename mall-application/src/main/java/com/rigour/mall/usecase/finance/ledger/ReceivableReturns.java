package com.rigour.mall.usecase.finance.ledger;

import com.rigour.mall.aftersale.api.AfterSaleCases;
import com.rigour.mall.aftersale.api.OrderAfterSaleReads;
import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.ledger.LedgerBalance;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderSettlementMode;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/** 在办退货可能改变应收净额，暂停人工核销。换货不影响收款，仓库办完也不代表退货已结案。 */
@Component
final class ReceivableReturns {
    static final String BLOCK_REASON = FinanceError.COLLECTION_RETURN_PENDING.detail();
    private static final Set<String> PENDING = Set.of("PENDING_REVIEW", "APPROVED", "RETURNING", "INSPECTING");
    private final OrderAfterSaleReads reads;
    private final AfterSaleCases cases;

    ReceivableReturns(OrderAfterSaleReads reads, AfterSaleCases cases) {
        this.reads = reads;
        this.cases = cases;
    }

    boolean pending(String orderNo) {
        return cases.heads(orderNo).stream()
                .anyMatch(head -> "RETURN_REFUND".equals(head.type()) && PENDING.contains(head.status()));
    }

    /** 收款提交必须在锁定全部关联订单后调用，售后申请和审核也先持有同一订单锁。 */
    Set<String> pending(Collection<LedgerBalance> rows, Map<String, OrderHead> orders) {
        var scope = new LinkedHashMap<Long, String>();
        for (var row : rows) {
            var order = orders.get(row.orderNo());
            if (order != null && order.settlementMode() == OrderSettlementMode.CREDIT && LedgerPolicy.open(row)) {
                scope.put(order.id(), order.orderNo());
            }
        }
        if (scope.isEmpty()) {
            return Set.of();
        }
        var active = reads.pendingOrders(scope).stream().map(scope::get).toList();
        if (active.isEmpty()) {
            return Set.of();
        }
        if (active.size() == 1) {
            String no = active.getFirst();
            return pending(no) ? Set.of(no) : Set.of();
        }
        // 批查主单类型及状态。明细接口内联商品行，历史缺行时回查主单，不能把换货一并拦截。
        var returns = new HashSet<String>();
        for (var item : cases.items(active)) {
            if (!PENDING.contains(item.status())) {
                continue;
            }
            if ("RETURN_REFUND".equals(item.type())) {
                returns.add(item.orderNo());
            }
        }
        // 同一订单可能同时有新换货和缺行的旧退货。仅对拟放行的在办单再核对全部主单。
        for (String no : active) {
            if (!returns.contains(no) && pending(no)) {
                returns.add(no);
            }
        }
        return returns;
    }
}
