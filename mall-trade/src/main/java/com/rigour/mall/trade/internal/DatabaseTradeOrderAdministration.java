package com.rigour.mall.trade.internal;

import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.trade.api.AdminOrderRequestFact;
import com.rigour.mall.trade.api.ExpiringCash;
import com.rigour.mall.trade.api.OrderInitialPrice;
import com.rigour.mall.trade.api.OrderPriceApproval;
import com.rigour.mall.trade.api.OrderPriceBaseLine;
import com.rigour.mall.trade.api.OrderPriceEvent;
import com.rigour.mall.trade.api.OrderSalesAdjustment;
import com.rigour.mall.trade.api.TradeError;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.trade.internal.model.AdminOrderPriceVersion;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 保留每个成交版本，并以订单行锁及并发版本保护后台写操作。 */
@Service
class DatabaseTradeOrderAdministration implements TradeOrderAdministration {
    private final TradeOrderAdministrationMapper mapper;
    private final IdGenerator ids;

    DatabaseTradeOrderAdministration(TradeOrderAdministrationMapper mapper, IdGenerator ids) {
        this.mapper = mapper;
        this.ids = ids;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public AdminOrderRequestFact reserveRequest(long actorId, String action, String key, String hash) {
        mapper.reserveRequest(ids.nextId(), actorId, action, key, hash);
        return mapper.request(actorId, action, key);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void completeRequest(long actorId, String action, String key, String response) {
        if (mapper.completeRequest(actorId, action, key, response) != 1) {
            throw new IllegalStateException("后台订单请求结果保存失败");
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Long lockOrder(String orderNo) {
        return mapper.lockOrder(orderNo);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public List<OrderPriceBaseLine> lockPriceLines(long orderId) {
        return mapper.lockPriceLines(orderId);
    }

    @Override
    public OrderInitialPrice initialPrice(long orderId) {
        return mapper.initialPrice(orderId);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public long adjustPrice(OrderSalesAdjustment change) {
        long id = ids.nextId();
        String source = change.restore() ? "SALES_RESTORE" : "SALES_ADJUST";
        var row = new AdminOrderPriceVersion(id, change.orderNo(), change.pricingVersion(), source, change.goodsAmount(),
                change.rate(), change.payableAmount(), change.ruleCode(), change.ruleName(), change.reason(),
                change.actorId(), change.actorId());
        if (mapper.insert(row) != 1 || mapper.adjustPrice(change) != 1) {
            throw TradeError.ORDER_VERSION_CHANGED.exception();
        }
        mapper.retireCurrentPrice(change.orderId(), id, change.actorId());
        if (mapper.updateItems(change) != change.lines().size()) {
            throw TradeError.ORDER_ITEM_VERSION_CHANGED.exception();
        }
        return id;
    }

    @Override
    public ExpiringCash expiredCashOrder(String orderNo) {
        return mapper.expiredCashOrder(orderNo);
    }

    @Override
    public LocalDateTime cashExpiryCutoff() {
        return mapper.cashExpiryCutoff();
    }

    @Override
    public List<ExpiringCash> expiredCash(ExpiringCash after, LocalDateTime before, int limit) {
        return mapper.expiredCash(after, before, limit);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void closeExpiredCash(ExpiringCash candidate, String channelReference) {
        if (mapper.closeExpiredCash(candidate) != 1 || mapper.logExpiry(ids.nextId(), candidate.orderNo()) != 1
                || mapper.recordExpiry(ids.nextId(), candidate, channelReference) != 1) {
            throw TradeError.EXPIRY_PAYMENT_CHANGED.exception();
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void closeLatePayment(String orderNo, long version, int pricingVersion, java.math.BigDecimal payableAmount,
                                 LocalDateTime deadline, String channelTxnNo) {
        if (orderNo == null || orderNo.isBlank() || version <= 0 || pricingVersion <= 0 || payableAmount == null
                || payableAmount.signum() <= 0 || deadline == null || channelTxnNo == null
                || channelTxnNo.isBlank() || channelTxnNo.length() > 128
                || channelTxnNo.codePoints().anyMatch(c -> Character.isWhitespace(c) || Character.isISOControl(c))) {
            throw TradeError.EXPIRY_PAYMENT_CHANGED.exception();
        }
        var locked = mapper.lockLatePayment(orderNo);
        if (locked == null || locked.version() != version || locked.pricingVersion() != pricingVersion
                || locked.payableAmount().compareTo(payableAmount) != 0 || !deadline.equals(locked.deadline())) {
            throw TradeError.EXPIRY_PAYMENT_CHANGED.exception();
        }
        if (mapper.closeLatePayment(locked) != 1 || mapper.logLatePayment(ids.nextId(), orderNo) != 1
                || mapper.recordLatePayment(ids.nextId(), locked, channelTxnNo) != 1) {
            throw TradeError.EXPIRY_PAYMENT_CHANGED.exception();
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void delete(long orderId, long version, long actorId) {
        if (mapper.deleteOrder(orderId, version, actorId) != 1) {
            throw TradeError.ORDER_VERSION_CHANGED.exception();
        }
        mapper.recordRemoval(ids.nextId(), orderId, actorId);
    }

    @Override
    public List<Long> fulfillmentActivityOrders(List<Long> orderIds) {
        return mapper.fulfillmentActivityOrders(orderIds);
    }

    @Override
    public List<OrderPriceApproval> priceApprovals(List<Long> orderIds) {
        return mapper.priceApprovals(orderIds);
    }

    @Override
    public List<OrderPriceEvent> priceEvents(long orderId) {
        return mapper.priceEvents(orderId);
    }

    @Override
    public List<String> awaitingSignature(String after, int limit) {
        return mapper.awaitingSignature(after, limit);
    }

    @Override
    public List<String> pendingFulfillments(String after, int limit) {
        return mapper.pendingFulfillments(after, limit);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Long lockPendingFulfillment(String orderNo) {
        return mapper.lockPendingFulfillment(orderNo);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int assignMissingWarehouses(String orderNo, String warehouseCode) {
        return mapper.assignItems(orderNo, warehouseCode) + mapper.assignGifts(orderNo, warehouseCode);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void release(com.rigour.mall.trade.api.OrderHead order, java.time.LocalDateTime releasedAt) {
        // 状态事件与后续出库、签收共用应用 UTC 时钟。到账或签约依据时间仍按原值单独校验。
        var occurredAt = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
        if (mapper.release(order, releasedAt) != 1 || mapper.logRelease(ids.nextId(), order, occurredAt) != 1
                || mapper.enqueueFulfillment(ids.nextId(), order.orderNo()) != 1) {
            throw TradeError.RELEASE_STATE_CHANGED.exception();
        }
    }
}
