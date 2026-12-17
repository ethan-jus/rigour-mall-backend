package com.rigour.mall.usecase.trade;

import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.supply.api.OrderFulfillment;
import com.rigour.mall.supply.api.OrderFulfillment.Progress;
import com.rigour.mall.supply.api.StockPlans.UrgentPlanLink;
import com.rigour.mall.trade.api.OrderReadLine;
import com.rigour.mall.usecase.supply.StockPlanWorkflow;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.interceptor.TransactionAspectSupport;

/** 仅在后台订单可见性校验通过后查询仓储进度。没有仓库实现时不额外开启事务。 */
@Service
final class OrderFulfillmentQuery {
    private static final Logger log = LoggerFactory.getLogger(OrderFulfillmentQuery.class);
    private final ObjectProvider<OrderFulfillment> provider;
    private final StockPlanWorkflow stockPlans;

    OrderFulfillmentQuery(ObjectProvider<OrderFulfillment> provider, StockPlanWorkflow stockPlans) {
        this.provider = provider;
        this.stockPlans = stockPlans;
    }

    /** 入口属于附加信息。无法核实目标权限时只关闭跳转，保留已经校验过的履约进度。 */
    List<UrgentPlanLink> readLinks(Actor actor, String orderNo) {
        try {
            return stockPlans.urgentPlanLinks(actor, orderNo);
        } catch (RuntimeException ex) {
            preserveRollback();
            log.warn("加急备货入口查询失败，traceId={} 订单号={} 异常={}",
                    MDC.get("orderTraceId"), OrderFulfillmentSnapshot.logCode(orderNo), ex.getClass().getSimpleName());
            return List.of();
        }
    }

    /** 缺少仓库实现、服务异常和错误回包均不代填进度。已有物流和签收信息可独立查看。 */
    OrderFulfillmentSnapshot read(String orderNo, long orderId, List<OrderReadLine> lines) {
        long start = System.nanoTime();
        String trace = MDC.get("orderTraceId");
        log.info("getFulfillmentProgress 查询履约进度，traceId={} 订单号={} 成交行数={}", trace, orderNo, lines.size());
        Progress result;
        try {
            var warehouse = provider.getIfAvailable();
            if (warehouse == null) {
                log.info("getFulfillmentProgress 暂未接入仓储服务，traceId={} 订单号={} 耗时毫秒={}",
                        trace, orderNo, elapsed(start));
                return null;
            }
            result = warehouse.getFulfillmentProgress(orderNo);
        } catch (RuntimeException ex) {
            preserveRollback();
            log.warn("getFulfillmentProgress 查询仓库进度失败，traceId={} 订单号={} 异常={} 耗时毫秒={}",
                    trace, orderNo, ex.getClass().getSimpleName(), elapsed(start));
            return null;
        }
        var snapshot = OrderFulfillmentSnapshot.match(orderNo, orderId, lines, result);
        if (snapshot == null) {
            log.warn("getFulfillmentProgress 订单、任务、分仓、数量或阶段不符，忽略进度，traceId={} 订单号={} 耗时毫秒={}",
                    trace, orderNo, elapsed(start));
        } else {
            log.info("getFulfillmentProgress 查询完成，traceId={} 订单号={} 阶段={} {} 耗时毫秒={}",
                    trace, orderNo, result.stage(), snapshot.logSummary(), elapsed(start));
        }
        return snapshot;
    }

    // 仓库若已标记事务必须回滚，明确回滚当前详情自己的只读事务，避免结束时再抛异常。
    // 不清除回滚标记，也不接管调用方的外层事务或任何写事务。
    private static void preserveRollback() {
        var tx = TransactionAspectSupport.currentTransactionStatus();
        if (tx.isNewTransaction() && tx.isReadOnly() && tx.isRollbackOnly()) {
            tx.setRollbackOnly();
        }
    }

    private static long elapsed(long start) {
        return (System.nanoTime() - start) / 1_000_000;
    }
}
