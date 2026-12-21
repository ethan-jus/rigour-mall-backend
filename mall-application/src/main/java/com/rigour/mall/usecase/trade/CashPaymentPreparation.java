package com.rigour.mall.usecase.trade;

import com.rigour.mall.catalog.api.CheckoutCatalog;
import com.rigour.mall.catalog.api.checkout.CheckoutOffer;
import com.rigour.mall.finance.api.ledger.FinanceLedgers;
import com.rigour.mall.finance.api.ledger.LedgerStatus;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.CheckoutBuyerReads;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderPaymentStage;
import com.rigour.mall.trade.api.OrderReadLine;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.OrderWorkflowStatus;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.trade.api.TradeOrderReads;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 新发起现金付款时的交易侧复核。已到账通知仍按原始流水处理，不引用当前货架。 */
@Service
public class CashPaymentPreparation {
    private static final Logger LOG = LoggerFactory.getLogger(CashPaymentPreparation.class);
    private final CheckoutBuyerReads buyers;
    private final TradeOrderAdministration commands;
    private final TradeOrderReads orders;
    private final FinanceLedgers finance;
    private final OrderOperatingPolicy policy;
    private final CheckoutCatalog catalog;

    CashPaymentPreparation(CheckoutBuyerReads buyers, TradeOrderAdministration commands, TradeOrderReads orders,
                           FinanceLedgers finance, OrderOperatingPolicy policy, CheckoutCatalog catalog) {
        this.buyers = buyers;
        this.commands = commands;
        this.orders = orders;
        this.finance = finance;
        this.policy = policy;
        this.catalog = catalog;
    }

    /** 仅返回服务端已核实的成交事实。金额为人民币分，截止时间为排他上限。 */
    public record Payable(String orderNo, int pricingVersion, long amountFen, Instant paymentDeadlineAt) {}

    /**
     * 支付方先处理幂等重放，仅在首次登记支付尝试的本地事务中调用，提交后再访问渠道。
     * @param buyerId 认证会话的会员主键
     * @param orderNo 本人现金订单号
     * @param pricingVersion 买家本次确认的成交版本
     * @return 同一事务内登记支付尝试的依据，不能跨请求复用
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Payable lockPayable(long buyerId, String orderNo, int pricingVersion) {
        ManageOrderOperations.requireOrderNumber(orderNo);
        if (pricingVersion < 1) throw BizException.badRequest("pricingVersion", "请重新确认订单报价版本");
        if (TransactionSynchronizationManager.isCurrentTransactionReadOnly()
                || !Objects.equals(TransactionSynchronizationManager.getCurrentTransactionIsolationLevel(),
                        TransactionDefinition.ISOLATION_READ_COMMITTED)) {
            throw new IllegalStateException("支付尝试须在读已提交的写事务内登记");
        }
        long start = System.nanoTime();
        try {
            var payable = verify(buyerId, orderNo, pricingVersion);
            LOG.info("现金支付复核通过，订单号={}，报价版本={}，耗时毫秒={}",
                    orderNo, pricingVersion, (System.nanoTime() - start) / 1_000_000);
            return payable;
        } catch (RuntimeException ex) {
            LOG.warn("现金支付复核中止，订单号={}，报价版本={}，原因={}，耗时毫秒={}",
                    orderNo, pricingVersion, ex instanceof BizException ? ex.getMessage() : ex.getClass().getSimpleName(),
                    (System.nanoTime() - start) / 1_000_000);
            throw ex;
        }
    }

    private Payable verify(long buyerId, String orderNo, int pricingVersion) {
        var buyer = buyers.lockActiveBuyer(buyerId);
        if (buyer == null || buyer.userId() != buyerId || buyer.userNo() == null || buyer.userNo().isBlank()) {
            throw BizException.forbidden("会员信息不可用，请重新登录");
        }
        Long id = commands.lockOrder(orderNo);
        var order = id == null ? null : orders.find(orderNo);
        if (order == null || id != order.id() || !orderNo.equals(order.orderNo()) || !buyer.userNo().equals(order.userNo())) {
            throw BizException.notFound("订单不存在或不可见");
        }
        if (order.settlementMode() != OrderSettlementMode.CASH || order.workflowStatus() != OrderWorkflowStatus.PENDING_PAY
                || order.paymentStage() != OrderPaymentStage.WAITING || order.paidAt() != null
                || order.completedAt() != null || order.closedAt() != null) {
            throw BizException.stateConflict("仅本人待支付的现金订单可发起付款");
        }
        if (!Objects.equals(order.pricingVersion(), pricingVersion) || order.payableAmount().signum() <= 0
                || !priceMatches(order)) {
            throw BizException.stateConflict("订单报价已变更或金额异常，请刷新后重新确认");
        }
        var bill = finance.receivableByOrder(orderNo, true);
        if (bill == null || !orderNo.equals(bill.orderNo()) || !Objects.equals(order.clubCode(), bill.clubCode())
                || bill.status() != LedgerStatus.OPEN || bill.paidAmount().signum() != 0 || bill.confirmedAt() != null
                || order.payableAmount().compareTo(bill.originalAmount()) != 0 || order.payableAmount().compareTo(bill.amount()) != 0) {
            throw BizException.stateConflict("订单与应收状态或金额不符，请核对账款");
        }
        if (policy.hasSettlementActivity(order)) {
            throw BizException.stateConflict("订单已有关联业务，请先核对付款或履约进度");
        }
        checkSaleLines(order);
        // 取得全部锁后重新读时钟，避免等锁期间越过付款期限。
        if (order.payExpireAt() == null || !order.payExpireAt().toInstant(ZoneOffset.UTC).isAfter(Instant.now())) {
            throw BizException.stateConflict("付款期限已过或缺失，请刷新订单");
        }
        return new Payable(orderNo, pricingVersion, order.payableAmount().movePointRight(2).longValueExact(),
                order.payExpireAt().toInstant(ZoneOffset.UTC));
    }

    private boolean priceMatches(OrderHead order) {
        if (order.pricingVersion() == 1) {
            var price = commands.initialPrice(order.id());
            return price != null && order.payableAmount().compareTo(price.payableAmount()) == 0;
        }
        var events = commands.priceEvents(order.id());
        return !events.isEmpty() && events.getLast().versionNo() == order.pricingVersion()
                && order.payableAmount().compareTo(events.getLast().afterPayableAmount()) == 0;
    }

    private void checkSaleLines(OrderHead order) {
        var lines = orders.lines(order.id()).stream().filter(row -> "SALE".equals(row.itemKind())).toList();
        if (lines.isEmpty() || lines.stream().anyMatch(row -> row.saleProductNo() == null || row.saleProductNo().isBlank()
                || row.quantity() <= 0 || row.shippedQty() != 0 || row.acceptedQty() != 0)) {
            throw BizException.stateConflict("订单实购明细异常，请核对商品和发货记录");
        }
        var numbers = lines.stream().map(OrderReadLine::saleProductNo).distinct().toList();
        var offers = catalog.offers(numbers, true).stream().collect(Collectors.toMap(CheckoutOffer::offerId, Function.identity()));
        for (var line : lines) {
            var offer = offers.get(line.saleProductNo());
            if (offer == null || !offer.skuCode().equals(line.skuCode()) || !offer.productCode().equals(line.productCode())
                    || offer.baseUnitPrice() == null || offer.baseUnitPrice().signum() <= 0) {
                throw BizException.stateConflict("订单商品已停售或暂不可售，请重新核对");
            }
        }
    }
}
