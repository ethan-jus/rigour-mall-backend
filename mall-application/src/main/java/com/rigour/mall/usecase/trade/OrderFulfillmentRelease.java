package com.rigour.mall.usecase.trade;

import com.rigour.mall.contract.api.CheckoutContracts;
import com.rigour.mall.credit.api.CheckoutCredit;
import com.rigour.mall.finance.api.ledger.FinanceLedgers;
import com.rigour.mall.finance.api.ledger.LedgerStatus;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.OrderWorkflowStatus;
import com.rigour.mall.trade.api.TradeError;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.usecase.finance.ledger.CashPaymentSettlement;
import com.rigour.mall.usecase.finance.ledger.ClosedCashPaymentMapper;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 仅接收支付、签约服务验真并落库后的通知。核验、放行、登记待推请求同事务提交，仓储另行接单。 */
@Service
public class OrderFulfillmentRelease {
    private static final Logger LOG = LoggerFactory.getLogger(OrderFulfillmentRelease.class);
    private final TradeOrderAdministration writes;
    private final TradeOrderReads orders;
    private final FinanceLedgers finance;
    private final CashPaymentSettlement settlement;
    private final CheckoutContracts contracts;
    private final CheckoutCredit credit;
    private final AdminOrderIdempotency retries;
    private final ClosedCashPaymentMapper closedPayments;

    OrderFulfillmentRelease(TradeOrderAdministration writes, TradeOrderReads orders, FinanceLedgers finance,
                            CashPaymentSettlement settlement, CheckoutContracts contracts, CheckoutCredit credit,
                            AdminOrderIdempotency retries, ClosedCashPaymentMapper closedPayments) {
        this.writes = writes;
        this.orders = orders;
        this.finance = finance;
        this.settlement = settlement;
        this.contracts = contracts;
        this.credit = credit;
        this.retries = retries;
        this.closedPayments = closedPayments;
    }

    /** 微信到账后调用。仅首次放行返回 true。金额、报价、时效和全额核销复用财务校验。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean releaseCash(String orderNo, String channelTransactionNo) {
        return release(orderNo, channelTransactionNo, OrderSettlementMode.CASH, OrderWorkflowStatus.PENDING_PAY);
    }

    /** 信用账期及货到付款签署后调用。仅首次放行返回 true，不写收款、不提前结清授信。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean releaseCredit(String orderNo, String contractNo) {
        return release(orderNo, contractNo, OrderSettlementMode.CREDIT, OrderWorkflowStatus.PENDING_SIGN);
    }

    private boolean release(String no, String evidence, OrderSettlementMode mode, OrderWorkflowStatus expected) {
        long start = System.nanoTime();
        if (no == null || !no.matches("[A-Za-z0-9._-]{1,32}") || evidence == null || evidence.isBlank()) {
            LOG.warn("订单放行参数无效，方式={}", mode);
            throw TradeError.RELEASE_REFERENCE_INVALID.exception();
        }
        DeliveryTransactionLog.observe("releaseOrder", no, "release-" + no, start);
        LOG.info("核验订单放行，订单号={}，方式={}", no, mode);
        try {
            if (writes.lockOrder(no) == null) {
                if (mode == OrderSettlementMode.CASH && no.equals(closedPayments.lockClosed(no))) {
                    return recordClosedPayment(no, evidence);
                }
                throw TradeError.RELEASE_ORDER_MISSING.exception();
            }
            var order = orders.find(no);
            if (order == null || !no.equals(order.orderNo()) || order.settlementMode() != mode) {
                throw TradeError.RELEASE_PAYMENT_MISMATCH.exception();
            }
            if (closedCash(order)) {
                return recordClosedPayment(no, evidence);
            }
            boolean pending = order.workflowStatus() == expected;
            // 同一单放行后即使已经出库、签收，原通知重试也不再次核销、占库存或触发备货。
            retries.run(0L, "RELEASE_ORDER", no, List.of(no, mode.name(), evidence), String.class, () -> {
                if (!pending || order.paidAt() != null || order.createdAt() == null || order.pricingVersion() == null
                        || order.payableAmount().signum() <= 0) {
                    throw TradeError.RELEASE_NOT_ALLOWED.exception();
                }
                return settleAndEnqueue(order, evidence);
            });
            LOG.info("订单放行处理结果，订单号={}，首次放行={}，耗时毫秒={}", no, pending, (System.nanoTime() - start) / 1_000_000);
            return pending;
        } catch (RuntimeException ex) {
            LOG.warn("订单放行失败，订单号={}，方式={}，耗时毫秒={}，原因={}", no, mode, (System.nanoTime() - start) / 1_000_000,
                    ex instanceof BizException biz ? biz.errorCode() : ex.getClass().getSimpleName());
            throw ex;
        }
    }

    /** 仅对已关闭且未放行的现金订单核对到账。候选读出后若状态已变，禁止转入核销或放行。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void reviewClosedCash(String no, String evidence) {
        if (no != null && no.equals(closedPayments.lockClosed(no))) {
            recordClosedPayment(no, evidence);
        }
    }

    private static boolean closedCash(OrderHead order) {
        return order.settlementMode() == OrderSettlementMode.CASH && order.paidAt() == null
                && (order.workflowStatus() == OrderWorkflowStatus.CANCELLED
                    || order.workflowStatus() == OrderWorkflowStatus.CLOSED);
    }

    // 未放行即关单后，支付方可能才通知扣款。按商户流水单独留痕，不复用放行键，不复活应收或生成仓储任务。
    private boolean recordClosedPayment(String orderNo, String evidence) {
        var receipts = finance.collectionTransactions(List.of(orderNo), true).stream()
                .filter(p -> orderNo.equals(p.orderNo()) && evidence != null && evidence.equals(p.transactionNo())
                        && p.verified() && "WECHAT".equals(p.channel())
                        && p.paymentTxnNo() != null && !p.paymentTxnNo().isBlank() && p.amount().signum() > 0
                        && p.paidAt() != null && !p.paidAt().isAfter(p.checkedAt()))
                .toList();
        if (receipts.size() != 1) throw TradeError.RECEIPT_NOT_UNIQUE.exception();
        var txn = receipts.getFirst();
        retries.run(0L, "REVIEW_CLOSED_PAYMENT", txn.paymentTxnNo(),
                List.of(orderNo, evidence, txn.amount(), txn.paidAt()), String.class, () -> {
                    LOG.warn("已关闭订单收到扣款通知，保留原单状态并转财务核对，订单号={}", orderNo);
                    return orderNo;
                });
        return false;
    }

    private String settleAndEnqueue(OrderHead order, String evidence) {
        String no = order.orderNo();
        if (order.settlementMode() == OrderSettlementMode.CASH) {
            finance.receivableByOrder(no, true);
            // 不能把另有待对账、退款中或异常的流水过滤后误判为唯一成功支付。
            var txns = finance.collectionTransactions(List.of(no), true);
            if (txns.size() != 1 || !txns.getFirst().verified()
                    || !evidence.equals(txns.getFirst().transactionNo()) || txns.getFirst().paidAt() == null) {
                throw TradeError.WECHAT_TRANSACTION_NOT_UNIQUE.exception();
            }
            writes.release(order, txns.getFirst().paidAt());
            settlement.settle(no, evidence);
        } else {
            writes.release(order, signedAt(order, evidence));
        }
        LOG.info("订单放行已登记待推仓储请求，订单号={}，方式={}，请求键=release-{}", no, order.settlementMode(), no);
        return OrderWorkflowStatus.TO_SHIP.name();
    }

    private LocalDateTime signedAt(OrderHead order, String contractNo) {
        String no = order.orderNo();
        if (order.clubCode() == null || order.creditDays() == null || order.creditDays() <= 0) {
            throw TradeError.CREDIT_ORDER_INCOMPLETE.exception();
        }
        var due = order.createdAt().atOffset(ZoneOffset.UTC).atZoneSameInstant(ZoneId.of("Asia/Shanghai"))
                .toLocalDate().plusDays(order.creditDays());
        var balance = finance.receivableByOrder(no, true);
        if (balance == null || !no.equals(balance.orderNo()) || !Objects.equals(order.clubCode(), balance.clubCode())
                || balance.status() != LedgerStatus.OPEN || balance.paidAmount().signum() != 0
                || balance.amount().compareTo(order.payableAmount()) != 0 || !due.equals(balance.dueDate())) {
            throw TradeError.CREDIT_LEDGER_MISMATCH.exception();
        }
        var signed = contracts.lockForRelease(no, order.clubCode(), order.userNo());
        if (signed == null || !contractNo.equals(signed.contractNo()) || !no.equals(signed.orderNo())
                || !"SIGNED".equals(signed.status()) || signed.signedAt() == null
                || signed.signedPdfKey() == null || signed.signedPdfKey().isBlank()
                || signed.amount().compareTo(order.payableAmount()) != 0 || signed.creditDays() != order.creditDays()
                || !due.equals(signed.dueDate())) {
            throw TradeError.CREDIT_CONTRACT_MISMATCH.exception();
        }
        if (!signed.receivableOnly() && !credit.lockReservation(no, order.clubCode(), order.payableAmount())) {
            throw TradeError.CREDIT_RESERVATION_MISSING.exception();
        }
        // 本人手签可以早于订单。新单最早在建单事务中放行，合同保留真实签署时刻。
        var signedAt = LocalDateTime.ofInstant(signed.signedAt(), ZoneOffset.UTC);
        if (signed.signedSnapshot()) {
            if (signedAt.isAfter(order.createdAt()) || !signed.signedAt().atZone(ZoneId.of("Asia/Shanghai"))
                    .toLocalDate().plusDays(signed.creditDays()).equals(due)) {
                throw TradeError.CREDIT_SIGNING_TIME_INVALID.exception();
            }
            return order.createdAt();
        }
        return signedAt;
    }
}
