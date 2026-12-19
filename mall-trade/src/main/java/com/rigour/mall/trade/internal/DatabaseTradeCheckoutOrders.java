package com.rigour.mall.trade.internal;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.foundation.PublicImageUrls;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.OrderSubmissionClaim;
import com.rigour.mall.trade.api.OrderSubmissionDraft;
import com.rigour.mall.trade.api.OrderSubmissionItem;
import com.rigour.mall.trade.api.OrderSubmissionReceipt;
import com.rigour.mall.trade.api.SalesOrderNumber;
import com.rigour.mall.trade.api.TradeCheckoutOrders;
import com.rigour.mall.trade.api.TradePaymentPolicy;
import com.rigour.mall.trade.internal.model.CheckoutOrderGiftRow;
import com.rigour.mall.trade.internal.model.CheckoutOrderInsert;
import com.rigour.mall.trade.internal.model.CheckoutOrderItemRow;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 在应用层已锁买家的事务中保存交易事实和快照。 */
@Service
class DatabaseTradeCheckoutOrders implements TradeCheckoutOrders {
    private static final TradePaymentPolicy DEFAULT_POLICY = new TradePaymentPolicy(null, null, 30);
    private static final String CART_CHANGED = "采购单商品、勾选状态或数量已变化，请重新结算";

    private final TradeCheckoutOrderMapper mapper;
    private final PublicImageUrls imageUrls;
    private final IdGenerator ids;
    private final SignedCreditVerification signatures;

    DatabaseTradeCheckoutOrders(TradeCheckoutOrderMapper mapper, IdGenerator ids, PublicImageUrls imageUrls,
                                SignedCreditVerification signatures) {
        this.signatures = signatures;
        this.mapper = mapper;
        this.imageUrls = imageUrls;
        this.ids = ids;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public OrderSubmissionClaim find(String userNo, String requestKey) {
        // 当前读在买家行锁之后执行，可见前一事务已提交的订单及第一版报价。
        var saved = mapper.lockReplay(userNo, requestKey);
        if (saved == null) {
            return null;
        }
        return new OrderSubmissionClaim(saved.requestHash(), saved.clubCode(), new OrderSubmissionReceipt(saved.orderId(), saved.orderNo(),
                1L, saved.pricingVersion(), saved.settlementMode(), saved.payableAmount(), saved.paymentDeadlineAt(),
                saved.termCode()));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean hasUsedQuote(String userNo, String quoteTokenHash) {
        return mapper.lockOrderByQuote(userNo, quoteTokenHash) != null;
    }

    @Override
    public TradePaymentPolicy paymentPolicy(LocalDateTime now) {
        var current = mapper.paymentPolicy(now);
        return current == null ? DEFAULT_POLICY : current;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void bindApproval(String orderNo, String userNo, String clubCode, String ownerPhone, String quoteTokenHash,
                             String approvalTokenHash) {
        if (mapper.bindApproval(orderNo, userNo, clubCode, ownerPhone, quoteTokenHash, approvalTokenHash) != 1) {
            throw new BizException(ErrorCode.ORDER_APPROVAL_TOKEN_INVALID, "负责人验证已失效或不适用于本次订单，请重新验证");
        }
    }

    @Override
    public void validateCart(String userNo, String clubCode, List<OrderSubmissionItem> items) {
        String cartClubCode = clubCode == null ? "" : clubCode;
        if (items.isEmpty() || mapper.countEligibleCartRows(userNo, cartClubCode, items) != items.size()) {
            throw BizException.stateConflict(CART_CHANGED);
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void removeFromCart(String userNo, String clubCode, List<OrderSubmissionItem> items) {
        String cartClubCode = clubCode == null ? "" : clubCode;
        if (items.isEmpty() || mapper.deductCart(userNo, cartClubCode, items) != items.size()) {
            throw BizException.stateConflict(CART_CHANGED);
        }
        mapper.deleteEmptyCartRows(userNo, cartClubCode, items);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public OrderSubmissionReceipt create(OrderSubmissionDraft draft) {
        draft.requireConsistentAmounts();
        boolean credit = draft.settlementMode() == OrderSettlementMode.CREDIT;
        if (credit != (draft.reservedOrderId() != null) || credit && draft.reservedOrderId() <= 0
                || !credit && (draft.termCode() != null || draft.creditTermDays() != null)) {
            throw BizException.stateConflict("订单编号、账期和结算方式不匹配，请重新预结算");
        }
        var items = draft.items().stream().map(item -> new CheckoutOrderItemRow(ids.nextId(), item,
                basePrice(item.unitPrice(), item.packQuantity()),
                item.coverFileKey() == null ? null : imageUrls.publicImageUrl(item.coverFileKey()).orElse(""))).toList();
        long orderId = credit ? draft.reservedOrderId() : ids.nextId();
        String orderNo = SalesOrderNumber.fromId(orderId);
        // 报价预留编号不代表已签署。写任何交易记录前必须锁定经核验的本人合同。
        if (credit && !signatures.matches(orderNo, draft)) {
            throw BizException.stateConflict("本次账期合同未签署或与订单不一致，请重新确认并签署");
        }
        long priceVersionId = ids.nextId();
        String status = draft.settlementMode() == OrderSettlementMode.CASH ? "PENDING_PAY" : "PENDING_SIGN";
        var order = new CheckoutOrderInsert(orderId, orderNo, draft.clubCode() == null ? "PERSONAL" : "CLUB", draft.settlementMode(),
                draft.userNo(), draft.clubCode(), draft.salesOwnerId(), draft.policyVersion(), 1,
                draft.goodsAmount(), draft.discountAmount(), draft.freightAmount(), draft.payableAmount(),
                draft.termCode(), draft.creditTermDays(), status, draft.buyerNote(), draft.buyerPhone(),
                draft.paymentDeadlineAt(), draft.createdAt());
        requireChanges(mapper.insert(order), 1);
        requireChanges(mapper.insertSubmission(orderId, orderNo, draft.requestKey(), draft.requestHash(),
                draft.quoteTokenHash(), draft.paymentDeadlineAt()), 1);
        requireChanges(mapper.insertAddress(ids.nextId(), orderNo, draft.address(), draft.createdAt()), 1);
        requireChanges(mapper.insertInitialPrice(priceVersionId, orderNo, draft.goodsAmount(), draft.discountRate(),
                draft.payableAmount(), draft.createdAt()), 1);
        requireChanges(mapper.insertItems(orderNo, items, draft.createdAt()), items.size());
        if (!draft.gifts().isEmpty()) {
            var gifts = draft.gifts().stream().map(gift -> new CheckoutOrderGiftRow(ids.nextId(), gift)).toList();
            requireChanges(mapper.insertGifts(orderNo, gifts, draft.createdAt()), gifts.size());
        }
        requireChanges(mapper.insertInitialStatus(ids.nextId(), orderNo, draft.buyerId(), status, draft.createdAt()), 1);
        return new OrderSubmissionReceipt(orderId, orderNo, 1L, 1, draft.settlementMode(), draft.payableAmount(),
                draft.paymentDeadlineAt(), draft.termCode());
    }

    private static BigDecimal basePrice(BigDecimal saleUnitPrice, int packQuantity) {
        return saleUnitPrice.divide(BigDecimal.valueOf(packQuantity), 2, RoundingMode.HALF_UP);
    }

    private static void requireChanges(int actual, int expected) {
        if (actual != expected) {
            throw new IllegalStateException("订单持久化写入数量与预期不一致");
        }
    }
}
