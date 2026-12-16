package com.rigour.mall.usecase.trade;

import com.rigour.mall.contract.api.CheckoutContracts;
import com.rigour.mall.credit.api.CheckoutCredit;
import com.rigour.mall.finance.api.ledger.FinanceLedgers;
import com.rigour.mall.finance.api.ledger.LedgerStatus;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.supply.api.OrderFulfillment;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.OrderWorkflowStatus;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.usecase.finance.ledger.CashPaymentSettlement;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 仅接收支付、签约服务验真并落库后的通知。在订单事务内复核已有事实，整单交给仓库拆任务。 */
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
    private final ObjectProvider<OrderFulfillment> supply;

    OrderFulfillmentRelease(TradeOrderAdministration writes, TradeOrderReads orders, FinanceLedgers finance,
                            CashPaymentSettlement settlement, CheckoutContracts contracts, CheckoutCredit credit,
                            AdminOrderIdempotency retries, ObjectProvider<OrderFulfillment> supply) {
        this.writes = writes;
        this.orders = orders;
        this.finance = finance;
        this.settlement = settlement;
        this.contracts = contracts;
        this.credit = credit;
        this.retries = retries;
        this.supply = supply;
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
            throw BizException.badRequest("放行须提供有效订单号和支付流水号或签约合同号");
        }
        LOG.info("核验订单放行，订单号={}，方式={}", no, mode);
        try {
            if (writes.lockOrder(no) == null) throw BizException.notFound("订单不存在或已删除");
            var order = orders.find(no);
            if (order == null || !no.equals(order.orderNo()) || order.settlementMode() != mode) {
                throw BizException.stateConflict("订单编号或支付方式不符");
            }
            boolean pending = order.workflowStatus() == expected;
            // 同一单放行后即使已经出库、签收，原通知重试也不再次核销、占库存或触发备货。
            retries.run(0L, "RELEASE_ORDER", no, List.of(no, mode.name(), evidence), String.class, () -> {
                if (!pending || order.paidAt() != null || order.createdAt() == null || order.pricingVersion() == null
                        || order.payableAmount().signum() <= 0) {
                    throw BizException.stateConflict("订单状态或报价不满足放行条件");
                }
                return dispatch(order, evidence);
            });
            LOG.info("订单放行处理结果，订单号={}，首次放行={}，耗时毫秒={}", no, pending, (System.nanoTime() - start) / 1_000_000);
            return pending;
        } catch (RuntimeException ex) {
            LOG.warn("订单放行失败，订单号={}，方式={}，耗时毫秒={}，原因={}", no, mode, (System.nanoTime() - start) / 1_000_000,
                    ex instanceof BizException biz ? biz.errorCode() : ex.getClass().getSimpleName());
            throw ex;
        }
    }

    private String dispatch(OrderHead order, String evidence) {
        var warehouse = supply.getIfAvailable();
        if (warehouse == null) {
            LOG.warn("createFulfillment 仓储服务暂不可用，保留原订单状态，订单号={}", order.orderNo());
            throw BizException.stateConflict("仓储接单服务暂不可用，保留原订单状态，等待重试");
        }
        String no = order.orderNo();
        var lines = orders.lines(order.id());
        if (lines.stream().noneMatch(l -> "SALE".equals(l.itemKind()))
                || lines.stream().anyMatch(l -> l.orderId() != order.id() || l.id() <= 0 || l.quantity() <= 0
                || l.shippedQty() != 0 || l.acceptedQty() != 0 || l.skuCode() == null || l.skuCode().isBlank()
                || l.defaultWarehouseCode() == null || l.defaultWarehouseCode().isBlank())) {
            throw BizException.stateConflict("订单成交明细、数量或默认发货仓不完整");
        }
        if (order.settlementMode() == OrderSettlementMode.CASH) {
            finance.receivableByOrder(no, true);
            var txns = finance.transactions(List.of(no), true);
            if (txns.size() != 1 || !evidence.equals(txns.getFirst().transactionNo()) || txns.getFirst().paidAt() == null) {
                throw BizException.stateConflict("找不到唯一匹配的有效微信支付流水");
            }
            writes.release(order, txns.getFirst().paidAt());
            settlement.settle(no, evidence);
        } else {
            writes.release(order, signedAt(order, evidence));
        }
        var sources = lines.stream().map(line -> new OrderFulfillment.Line(line.itemKind(), line.id(),
                line.skuCode(), line.defaultWarehouseCode(), line.quantity())).toList();
        var command = new OrderFulfillment.Create(no, "release-" + no, sources);
        long start = System.nanoTime();
        LOG.info("createFulfillment 请求仓库接单，订单号={} 请求键={} 明细数={} 发货仓={}", no, command.requestKey(),
                sources.size(), sources.stream().map(OrderFulfillment.Line::defaultWarehouseCode).distinct().toList());
        try {
            var result = warehouse.createFulfillment(command);
            if (!OrderFulfillmentSnapshot.created(no, order.id(), lines, result)) {
                LOG.warn("createFulfillment 订单、明细、分仓、数量或阶段不符，订单号={} 返回阶段={}",
                        no, result == null ? null : result.stage());
                throw BizException.stateConflict("仓库接单结果的订单、明细、分仓、数量或阶段不符");
            }
            LOG.info("createFulfillment 仓库接单，订单号={} 阶段={} 明细数={} 预占={} 缺货={} 耗时毫秒={}",
                    no, result.stage(), result.lines().size(), result.lines().stream().mapToLong(l -> l.reservedQty()).sum(),
                    result.lines().stream().mapToLong(l -> l.shortageQty()).sum(), (System.nanoTime() - start) / 1_000_000);
            return result.stage().name();
        } catch (RuntimeException ex) {
            LOG.warn("createFulfillment 仓库接单失败，订单号={} 请求键={} 异常={} 耗时毫秒={}", no, command.requestKey(),
                    ex instanceof BizException biz ? biz.errorCode() : ex.getClass().getSimpleName(),
                    (System.nanoTime() - start) / 1_000_000);
            throw ex;
        }
    }

    private LocalDateTime signedAt(OrderHead order, String contractNo) {
        String no = order.orderNo();
        if (order.clubCode() == null || order.creditDays() == null || order.creditDays() <= 0) {
            throw BizException.stateConflict("订单缺少俱乐部或成交账期");
        }
        var due = order.createdAt().atOffset(ZoneOffset.UTC).atZoneSameInstant(ZoneId.of("Asia/Shanghai"))
                .toLocalDate().plusDays(order.creditDays());
        var balance = finance.receivableByOrder(no, true);
        if (balance == null || !no.equals(balance.orderNo()) || !Objects.equals(order.clubCode(), balance.clubCode())
                || balance.status() != LedgerStatus.OPEN || balance.paidAmount().signum() != 0
                || balance.amount().compareTo(order.payableAmount()) != 0 || !due.equals(balance.dueDate())) {
            throw BizException.stateConflict("账期应收与订单或冻结到期日不符");
        }
        var signed = contracts.lockForRelease(no, order.clubCode(), order.userNo());
        if (signed == null || !contractNo.equals(signed.contractNo()) || !no.equals(signed.orderNo())
                || !"SIGNED".equals(signed.status()) || signed.signedAt() == null
                || signed.signedPdfKey() == null || signed.signedPdfKey().isBlank()
                || signed.amount().compareTo(order.payableAmount()) != 0 || signed.creditDays() != order.creditDays()
                || !due.equals(signed.dueDate())) {
            throw BizException.stateConflict("本人签署合同的原件、金额或账期不匹配");
        }
        if (!credit.lockReservation(no, order.clubCode(), order.payableAmount())) {
            throw BizException.stateConflict("该订单未在有效俱乐部账户足额预占授信");
        }
        return LocalDateTime.ofInstant(signed.signedAt(), ZoneOffset.UTC);
    }
}
