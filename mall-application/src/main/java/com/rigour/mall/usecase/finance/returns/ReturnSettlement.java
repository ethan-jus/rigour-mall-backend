package com.rigour.mall.usecase.finance.returns;

import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.trade.api.OrderSettlementMode;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

/** 仅按已核实的原单快照试算，不读写账户，不代表调账、核销或退款成功。 */
public final class ReturnSettlement {
    private ReturnSettlement() {}

    /** 四项互斥，分别为累计生效调减、成功退款、在途调减和在途退款，均按原单行归集。 */
    public record Processed(BigDecimal adjusted, BigDecimal refunded,
                            BigDecimal adjusting, BigDecimal refunding) {
        public static final Processed NONE = new Processed(BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO);

        Processed plus(Processed other) {
            return new Processed(adjusted.add(other.adjusted), refunded.add(other.refunded),
                    adjusting.add(other.adjusting), refunding.add(other.refunding));
        }

        BigDecimal total() {
            return adjusted.add(refunded).add(adjusting).add(refunding);
        }
    }

    /** 只传本订单关联的原占额与已释放额。已核实无记录且无历史时传 NONE，未知不可代填零。 */
    public record Credit(boolean hasHistory, BigDecimal reserved, BigDecimal released) {
        public static final Credit NONE = new Credit(false, BigDecimal.ZERO, BigDecimal.ZERO);
    }

    /** received 为原实收核销额，不扣退款。processed 为独立对账的全单累计数，含运费。 */
    public record Order(String orderNo, int priceVersion, OrderSettlementMode mode, BigDecimal payable,
                        BigDecimal received, Processed processed, Credit credit) {}

    /** 仅传实购行。gross、net 分别为该版本行折前、折后总额，approved 为含本次的累计核准实退基础件数。 */
    public record Line(String orderNo, long itemId, int priceVersion, String skuCode, int saleQuantity, int packQuantity,
                       int baseQuantity, BigDecimal gross, BigDecimal net, int approved, Processed processed) {}

    /** 运费按单独核准的累计金额处理，不能根据退货件数推定。 */
    public record Freight(BigDecimal charged, BigDecimal approved, Processed processed) {}

    /** approved 为累计核准额，available 为扣除历史已办和在途后的本次可处理额。 */
    public record LineAmount(long itemId, BigDecimal approved, BigDecimal available) {}

    /** 按基础件归并各实购规格，金额不含运费，用于复核原赠品资格。 */
    public record Goods(BigDecimal gross, Map<String, Integer> quantities) {
        public Goods {
            quantities = Map.copyOf(quantities);
        }
    }

    /** 金额均为元。余额为在途和本次处理均成功后的预计值，历史部分收款必须人工核实。 */
    public record Estimate(String orderNo, int priceVersion, List<LineAmount> lines, BigDecimal freight,
                           BigDecimal available, BigDecimal adjustment, BigDecimal refund, BigDecimal release,
                           BigDecimal unpaidAfter, BigDecimal netReceivedAfter, boolean closeUnpaid,
                           boolean partialReceipt, Goods original, Goods remaining) {}

    /** 输入有效成交版本的全部实购行及已核实的累计事实。缺失、重复或相互矛盾时抛出业务冲突。 */
    public static Estimate estimate(Order order, List<Line> lines, Freight freight) {
        require(order != null && order.orderNo() != null && !order.orderNo().isBlank()
                && order.priceVersion() > 0 && order.mode() != null && lines != null && !lines.isEmpty()
                && freight != null, FinanceError.RETURN_ORDER_INCOMPLETE);
        var ids = new HashSet<Long>();
        var amounts = new ArrayList<LineAmount>();
        var original = new HashMap<String, Integer>();
        var remaining = new HashMap<String, Integer>();
        BigDecimal charged = money(freight.charged());
        BigDecimal approved = money(freight.approved());
        require(approved.compareTo(charged) <= 0, FinanceError.RETURN_FREIGHT_EXCEEDED);
        var processed = checked(freight.processed());
        BigDecimal freightNow = available(approved, processed);
        BigDecimal gross = BigDecimal.ZERO;
        BigDecimal remainingGross = BigDecimal.ZERO;
        for (var line : lines) {
            require(line != null && order.orderNo().equals(line.orderNo())
                    && line.itemId() > 0 && ids.add(line.itemId())
                    && line.priceVersion() == order.priceVersion() && line.skuCode() != null && !line.skuCode().isBlank(),
                    FinanceError.RETURN_PRICE_MISMATCH);
            require(line.saleQuantity() > 0 && line.packQuantity() > 0
                    && (long) line.saleQuantity() * line.packQuantity() == line.baseQuantity()
                    && line.approved() >= 0 && line.approved() <= line.baseQuantity(), FinanceError.RETURN_PACK_MISMATCH);
            BigDecimal before = money(line.gross());
            BigDecimal net = money(line.net());
            require(net.compareTo(before) <= 0, FinanceError.RETURN_NET_EXCEEDED);
            BigDecimal value = allocated(net, line);
            var history = checked(line.processed());
            amounts.add(new LineAmount(line.itemId(), value, available(value, history)));
            processed = processed.plus(history);
            approved = approved.add(value);
            charged = charged.add(net);
            gross = gross.add(before);
            remainingGross = remainingGross.add(before.subtract(allocated(before, line)));
            add(original, line.skuCode(), line.baseQuantity());
            add(remaining, line.skuCode(), line.baseQuantity() - line.approved());
        }
        require(charged.compareTo(money(order.payable())) == 0 && approved.compareTo(charged) <= 0,
                FinanceError.RETURN_ORDER_AMOUNT_MISMATCH);
        require(processed.equals(checked(order.processed())), FinanceError.RETURN_RECORD_MISMATCH);
        BigDecimal received = money(order.received());
        BigDecimal unpaid = charged.subtract(received).subtract(processed.adjusted());
        BigDecimal free = unpaid.subtract(processed.adjusting());
        BigDecimal held = received.subtract(processed.refunded()).subtract(processed.refunding());
        require(free.signum() >= 0 && held.signum() >= 0
                && (free.signum() == 0 || held.compareTo(received) == 0), FinanceError.RETURN_FUNDS_MISMATCH);
        require(order.mode() != OrderSettlementMode.CASH || received.compareTo(charged) == 0,
                FinanceError.RETURN_CASH_UNCONFIRMED);
        BigDecimal available = available(approved, processed);
        BigDecimal adjust = available.min(free);
        BigDecimal refund = available.subtract(adjust);
        require(refund.compareTo(held) <= 0, FinanceError.RETURN_REFUND_EXCEEDED);
        BigDecimal release = creditRelease(order, unpaid, adjust);
        boolean close = received.signum() == 0 && adjust.signum() > 0 && adjust.compareTo(unpaid) == 0;
        return new Estimate(order.orderNo(), order.priceVersion(), List.copyOf(amounts), freightNow,
                available, adjust, refund, release, free.subtract(adjust), held.subtract(refund),
                close, received.signum() > 0 && unpaid.signum() > 0,
                new Goods(gross, original), new Goods(remainingGross, remaining));
    }

    private static BigDecimal creditRelease(Order order, BigDecimal unpaid, BigDecimal adjustment) {
        var credit = order.credit();
        require(credit != null, FinanceError.RETURN_CREDIT_MISSING);
        var reserved = money(credit.reserved());
        var released = money(credit.released());
        if (!credit.hasHistory()) {
            require(reserved.signum() == 0 && released.signum() == 0, FinanceError.RETURN_CREDIT_UNEXPECTED);
            return BigDecimal.ZERO;
        }
        var remaining = reserved.subtract(released);
        require(order.mode() == OrderSettlementMode.CREDIT && reserved.signum() > 0
                && reserved.compareTo(order.payable()) == 0 && remaining.compareTo(unpaid) == 0,
                FinanceError.RETURN_CREDIT_MISMATCH);
        return adjustment.min(remaining);
    }

    private static BigDecimal allocated(BigDecimal amount, Line line) {
        return allocated(amount, line, line.approved());
    }

    static BigDecimal allocated(BigDecimal amount, Line line, int quantity) {
        // 先向下取到每件整分，尾差只归最后一件。按累计件数算，分几次退都得到同一累计额。
        return quantity == line.baseQuantity() ? amount
                : amount.divide(BigDecimal.valueOf(line.baseQuantity()), 2, RoundingMode.DOWN)
                        .multiply(BigDecimal.valueOf(quantity));
    }

    private static BigDecimal available(BigDecimal approved, Processed processed) {
        var value = approved.subtract(processed.total());
        require(value.signum() >= 0, FinanceError.RETURN_APPROVAL_EXCEEDED);
        return value;
    }

    private static Processed checked(Processed value) {
        require(value != null, FinanceError.RETURN_RECORD_MISSING);
        return new Processed(money(value.adjusted()), money(value.refunded()),
                money(value.adjusting()), money(value.refunding()));
    }

    private static void add(Map<String, Integer> quantities, String sku, int quantity) {
        long total = (long) quantities.getOrDefault(sku, 0) + quantity;
        require(total <= Integer.MAX_VALUE, FinanceError.RETURN_QUANTITY_OVERFLOW);
        quantities.put(sku, (int) total);
    }

    static BigDecimal money(BigDecimal value) {
        require(value != null && value.signum() >= 0 && value.scale() <= 2
                && value.precision() - (long) value.scale() <= 16, FinanceError.RETURN_AMOUNT_INVALID);
        return value.setScale(2, RoundingMode.UNNECESSARY);
    }

    static void require(boolean valid, FinanceError error) {
        if (!valid) {
            throw error.exception();
        }
    }
}
