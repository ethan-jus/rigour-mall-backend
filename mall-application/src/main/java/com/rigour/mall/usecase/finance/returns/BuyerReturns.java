package com.rigour.mall.usecase.finance.returns;

import com.rigour.mall.aftersale.api.AfterSaleCases;
import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.OrderReturns;
import com.rigour.mall.usecase.aftersale.AfterSaleAccess;
import com.rigour.mall.usecase.aftersale.AfterSaleCommands;
import com.rigour.mall.usecase.aftersale.AfterSaleForms;
import com.rigour.mall.usecase.aftersale.AfterSaleQueries;
import com.rigour.mall.usecase.aftersale.AfterSaleView;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 小程序只允许本人基于原签收明细试算和申请。身份与可申请数量复用公共售后规则。 */
@Service
public class BuyerReturns {
    private final AfterSaleQueries sales;
    private final AfterSaleCommands commands;
    private final AfterSaleCases cases;
    private final SalesReturns settlement;
    private final OrderReturns returns;

    BuyerReturns(AfterSaleQueries sales, AfterSaleCommands commands, AfterSaleCases cases,
                 SalesReturns settlement, OrderReturns returns) {
        this.sales = sales;
        this.commands = commands;
        this.cases = cases;
        this.settlement = settlement;
        this.returns = returns;
    }

    /** 基础件及原始成交行，本次金额不含运费。 */
    @Schema(name = "OrderRefundPortion")
    public record Portion(String itemId, int quantity, BigDecimal amount) {}

    /** 未核准前只展示预计退款和预计冲减，两者不得重复相加后再付。 */
    @Schema(name = "OrderRefundQuote")
    public record Quote(String orderNo, int priceVersion, BigDecimal refundAmount,
                        BigDecimal adjustmentAmount, List<Portion> items) {}

    /** 售后与资金状态独立，尚未核定时金额为空，不回传微信或银行凭据。 */
    @Schema(name = "OrderRefundProgress")
    public record Progress(String afterSaleNo, String afterSaleStatus,
                           @Schema(description = "待财务核实时为 REVIEW，退款单号和两项金额均为空。") String settlementStatus,
                           String refundNo, BigDecimal refundAmount, BigDecimal adjustmentAmount) {}

    /** 同一成交行的多次签收先按实签行验量，再合并计算，避免重复分摊尾差。 */
    @Transactional(readOnly = true)
    public Quote estimate(long buyerId, String orderNo, List<AfterSaleForms.Selection> items) {
        var goods = sales.options(AfterSaleAccess.buyer(buyerId), orderNo).items().stream()
                .collect(Collectors.toMap(AfterSaleView.Goods::receiptId, Function.identity()));
        var seen = new HashSet<Long>();
        var selected = new HashMap<Long, Integer>();
        for (var item : items) {
            var origin = goods.get(item.receiptId());
            if (origin == null || !("SALE".equals(origin.itemKind()) || "GIFT".equals(origin.itemKind())) || !seen.add(item.receiptId())
                    || item.quantity() < 1 || item.quantity() > origin.available()) {
                throw FinanceError.RETURN_SELECTION_INVALID.exception();
            }
            if ("GIFT".equals(origin.itemKind())) continue;
            selected.merge(origin.sourceId(), item.quantity(), Math::addExact);
        }
        if (selected.isEmpty()) throw FinanceError.RETURN_ITEMS_REQUIRED.field("items");
        var quote = settlement.quote(orderNo, selected, false);
        return new Quote(orderNo, quote.priceVersion(), quote.refund(), quote.adjustment(),
                quote.lines().stream().filter(line -> selected.containsKey(line.itemId()))
                        .map(line -> new Portion(Long.toString(line.itemId()), selected.get(line.itemId()),
                                line.available())).toList());
    }

    /** 与已有售后入口共用幂等键、审核流程和凭证校验，不接受客户端金额。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AfterSaleForms.Result apply(long buyerId, String no, String key, AfterSaleForms.Apply form) {
        var access = AfterSaleAccess.buyer(buyerId);
        if (form.type() != AfterSaleForms.Type.RETURN_REFUND) {
            throw FinanceError.RETURN_ITEMS_REQUIRED.field("items");
        }
        // 先由公共售后锁单，再读取实签占用。锁前调用 options 会缓存旧余量，并发退换可能重复占量。
        var result = commands.apply(access, no, key, form);
        // 公共售后持有订单锁并完成幂等判定后，复核本次实际占用的行。已审核的重试不再重新申请。
        var items = cases.items(List.of(no)).stream().filter(i -> result.afterSaleNo().equals(i.no())).toList();
        if (items.isEmpty()) throw FinanceError.RETURN_LINES_MISSING.exception();
        // 只认本次申请绑定的实购行。纯赠品及财务校验失败时，申请、凭证和占量随同一事务回滚。
        if (items.stream().noneMatch(item -> "SALE".equals(item.kind()))) {
            throw FinanceError.RETURN_ITEMS_REQUIRED.field("items");
        }
        if ("PENDING_REVIEW".equals(items.getFirst().status())) {
            var selected = new HashMap<Long, Integer>();
            items.stream().filter(item -> "SALE".equals(item.kind()))
                    .forEach(item -> selected.merge(item.sourceId(), item.applied(), Math::addExact));
            settlement.quote(no, selected, false);
        }
        return result;
    }

    /** 每次查询重新核对买家，不能通过售后编号探查其他会员。 */
    @Transactional(readOnly = true)
    public List<Progress> progress(long buyerId, String orderNo) {
        sales.options(AfterSaleAccess.buyer(buyerId), orderNo);
        var posted = returns.entries(orderNo).stream().filter(e -> e.afterSaleNo() != null)
                .collect(Collectors.groupingBy(OrderReturns.Entry::afterSaleNo));
        var heads = cases.heads(orderNo).stream()
                .filter(h -> orderNo.equals(h.orderNo()) && "RETURN_REFUND".equals(h.type())).toList();
        var reviews = AfterSaleSettlement.reviews(returns, orderNo, heads, posted.keySet());
        return heads.stream().map(h -> {
            var entries = posted.get(h.no());
            if (entries == null) {
                return new Progress(h.no(), h.status(), reviews.contains(h.no()) ? "REVIEW" : "NOT_POSTED",
                        null, null, null);
            }
            if (entries.size() != 1 || AfterSaleSettlement.requiresReview(orderNo, entries.getFirst())) {
                return new Progress(h.no(), h.status(), "REVIEW", null, null, null);
            }
            var entry = entries.getFirst();
            boolean refund = entry.refundNo() != null;
            return new Progress(h.no(), h.status(), refund ? entry.refundStatus() : entry.status(), entry.refundNo(),
                    refund ? entry.amount() : BigDecimal.ZERO, refund ? BigDecimal.ZERO : entry.amount());
        }).toList();
    }
}
