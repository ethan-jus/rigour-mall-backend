package com.rigour.mall.usecase.trade;

import com.rigour.mall.contract.api.CheckoutContracts;
import com.rigour.mall.supply.api.OrderFulfillment;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 仅仓储接单服务可用时扫描待签订单，签约通知遗漏或首次接单回滚时自动重查。 */
@Component
class SignedOrderRecovery {
    private static final Logger LOG = LoggerFactory.getLogger(SignedOrderRecovery.class);
    private static final int BATCH = 50;
    private final ObjectProvider<OrderFulfillment> warehouse;
    private final TradeOrderAdministration orders;
    private final CheckoutContracts contracts;
    private final OrderFulfillmentRelease release;
    private String after;

    SignedOrderRecovery(ObjectProvider<OrderFulfillment> warehouse, TradeOrderAdministration orders,
                        CheckoutContracts contracts, OrderFulfillmentRelease release) {
        this.warehouse = warehouse;
        this.orders = orders;
        this.contracts = contracts;
        this.release = release;
    }

    /** 只读批查候选，按单号去重、每单独立事务。扫描至尾部后重新核对之前失败的订单。 */
    @Scheduled(initialDelay = 30000, fixedDelay = 30000)
    public void retry() {
        if (warehouse.getIfAvailable() == null) return;
        var pending = orders.awaitingSignature(after, BATCH);
        if (!pending.isEmpty()) {
            var signed = contracts.signedOrders(pending);
            LOG.debug("批量核对账期签约放行，待签订单数={}，已签回执数={}", pending.size(), signed.size());
            for (var receipt : signed) {
                try {
                    release.releaseCredit(receipt.orderNo(), receipt.contractNo());
                } catch (RuntimeException ex) {
                    LOG.warn("签约放行待重试，订单号={}，异常类型={}", receipt.orderNo(), ex.getClass().getSimpleName());
                }
            }
        }
        after = pending.size() < BATCH ? null : pending.getLast();
    }
}
