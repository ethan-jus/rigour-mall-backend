package com.rigour.mall.usecase.finance.returns;

import static com.rigour.mall.usecase.finance.returns.ReturnSettlement.require;

import com.rigour.mall.aftersale.api.AfterSaleCases;
import com.rigour.mall.credit.api.ReturnCredits;
import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.OrderReturns;
import com.rigour.mall.finance.api.ledger.FinanceLedgers;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderReadLine;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.usecase.finance.ledger.CreditEvidence;
import com.rigour.mall.usecase.trade.checkout.FrozenGiftRules;
import com.rigour.mall.usecase.trade.view.OrderDetail.GiftReview;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** 仅供授权后的订单详情查询。使用已入账的实购分摊和赠品实收记录，不参与退款或结案事务。 */
@Component
public class ReturnGiftReviews {
    private final TradeOrderReads orders;
    private final OrderReturns returns;
    private final FinanceLedgers ledgers;
    private final ReturnCredits credits;
    private final CreditEvidence contracts;
    private final AfterSaleCases cases;

    ReturnGiftReviews(TradeOrderReads orders, OrderReturns returns, FinanceLedgers ledgers,
                      ReturnCredits credits, AfterSaleCases cases, CreditEvidence contracts) {
        this.contracts = contracts;
        this.orders = orders;
        this.returns = returns;
        this.ledgers = ledgers;
        this.credits = credits;
        this.cases = cases;
    }

    public List<GiftReview> read(OrderHead order, List<OrderReadLine> lines) {
        var gifts = lines.stream().filter(l -> "GIFT".equals(l.itemKind())).toList();
        if (gifts.isEmpty()) return List.of();
        var no = order.orderNo();
        var history = returns.entries(no);
        if (history.isEmpty()) return List.of();
        try {
            var ledger = ledgers.receivableByOrder(no, false);
            require(ledger != null && order.pricingVersion() != null, FinanceError.GIFT_PRICE_MISSING);
            boolean receivableOnly = contracts.check(order, ledger, false);
            var posted = ReturnQuote.reconcile(order, lines, ledger, receivableOnly, credits.find(no, false), history,
                    returns.parts(no), Map.of());
            var terms = new HashMap<Long, TradeOrderReads.GiftTerms>();
            for (var term : orders.giftTerms(no)) {
                require(terms.put(term.id(), term) == null, FinanceError.GIFT_SNAPSHOT_DUPLICATE);
            }
            var handled = history.stream().map(OrderReturns.Entry::afterSaleNo).filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            var received = new HashMap<Long, Integer>();
            for (var item : cases.items(List.of(no))) {
                if (!handled.contains(item.no()) || !"GIFT".equals(item.kind())) continue;
                require("RETURN_REFUND".equals(item.type()) && no.equals(item.orderNo())
                        && gifts.stream().anyMatch(g -> g.id() == item.sourceId() && Objects.equals(item.skuCode(), g.skuCode())),
                        FinanceError.GIFT_RETURN_MISMATCH);
                if ("WAITING".equals(item.progress()) && item.received() == 0 && item.approved() > 0) continue;
                require("DONE".equals(item.progress()) && item.received() == item.approved() && item.received() > 0,
                        FinanceError.GIFT_RETURN_MISMATCH);
                received.merge(item.sourceId(), item.received(), Math::addExact);
            }
            return gifts.stream().map(g -> review(g, posted, terms.get(g.id()), received.getOrDefault(g.id(), 0))).toList();
        } catch (BizException | ArithmeticException invalid) {
            return gifts.stream().map(g -> new GiftReview(g.skuCode(), g.productName(), null, null)).toList();
        }
    }

    private GiftReview review(OrderReadLine gift, ReturnSettlement.Estimate posted,
                              TradeOrderReads.GiftTerms term, int recovered) {
        try {
            require(term != null && term.snapshot() != null && gift.shippedQty() >= gift.acceptedQty()
                    && gift.acceptedQty() >= recovered && gift.acceptedQty() > 0, FinanceError.GIFT_RECEIPT_MISSING);
            var rule = FrozenGiftRules.read(term.snapshot());
            require(rule != null && rule.gift() != null && rule.gift().unitMode() != null
                    && rule.gift().unitMode().name().equals(gift.saleUnit())
                    && Objects.equals(gift.packQty(), rule.gift().packQty())
                    && Objects.equals(gift.saleQuantity(), rule.gift().quantity()), FinanceError.GIFT_UNIT_MISMATCH);
            var original = new ReturnGifts.Gift(posted.orderNo(), term.ruleNo(), rule.version(), gift.skuCode(),
                    gift.quantity(), gift.acceptedQty(), recovered, 0);
            var result = ReturnGifts.estimate(posted, original, rule);
            return new GiftReview(gift.skuCode(), gift.productName(), result.toRecover(), recovered);
        } catch (BizException | ArithmeticException invalid) {
            return new GiftReview(gift.skuCode(), gift.productName(), null, recovered);
        }
    }
}
