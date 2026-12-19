package com.rigour.mall.usecase.trade;

import com.rigour.mall.aftersale.api.OrderAfterSaleReads;
import com.rigour.mall.contract.api.OrderAgreementFact;
import com.rigour.mall.contract.api.OrderContractReads;
import com.rigour.mall.credit.api.PaymentTerms;
import com.rigour.mall.customer.api.CheckoutClubOption;
import com.rigour.mall.customer.api.CheckoutCustomerReads;
import com.rigour.mall.finance.api.InvoiceStatus;
import com.rigour.mall.finance.api.OrderFinanceReads;
import com.rigour.mall.finance.api.OrderInvoiceRead;
import com.rigour.mall.finance.api.OrderReceivableFact;
import com.rigour.mall.finance.api.ledger.FinanceLedgers;
import com.rigour.mall.finance.api.ledger.OrderReceivables;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.identity.api.CheckoutBuyer;
import com.rigour.mall.identity.api.CheckoutBuyerReads;
import com.rigour.mall.integration.cos.CosObjectStorage;
import com.rigour.mall.supply.api.OrderFulfillment;
import com.rigour.mall.supply.api.OrderSupplyReads;
import com.rigour.mall.trade.api.MemberOrders;
import com.rigour.mall.trade.api.OrderAddress;
import com.rigour.mall.trade.api.OrderFulfillmentStatus;
import com.rigour.mall.trade.api.OrderGoodsSummary;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderPaymentCandidate;
import com.rigour.mall.trade.api.OrderPaymentStage;
import com.rigour.mall.trade.api.OrderPaymentStatus;
import com.rigour.mall.trade.api.OrderReadFilters;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.OrderWorkflowStatus;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.trade.api.TradeOrderRefunds;
import com.rigour.mall.usecase.finance.InvoiceEligibility;
import com.rigour.mall.usecase.finance.ledger.CreditEvidence;
import com.rigour.mall.usecase.finance.returns.SalesReturns;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 小程序订单。先限定本人或负责门店，再查财务、仓配和售后，不向客户端暴露内部操作权限。 */
@Service
@Transactional(readOnly = true)
public class MiniMemberOrders {
    private static final int BATCH = 200;
    private static final ZoneId BEIJING = ZoneId.of("Asia/Shanghai");
    private final PaymentTerms terms;
    private final OrderContractReads contracts;
    private final OrderOperatingPolicy policy;
    private final CheckoutBuyerReads buyers;
    private final CheckoutCustomerReads clubs;
    private final TradeOrderReads orders;
    private final MemberOrders members;
    private final TradeOrderAdministration writes;
    private final OrderFinanceReads finance;
    private final InvoiceEligibility invoiceEligibility;
    private final OrderReceivables receivables;
    private final FinanceLedgers ledgers;
    private final OrderSupplyReads supply;
    private final OrderAfterSaleReads afterSales;
    private final CosObjectStorage images;
    private final AdminOrderIdempotency retries;
    private final SalesReturns refunds;
    private final TradeOrderRefunds progress;
    private final MiniOrderSignatures signatures;
    private final boolean paidCancellationEnabled;
    private final ObjectProvider<OrderFulfillment> fulfillment;

    MiniMemberOrders(CheckoutBuyerReads buyers, CheckoutCustomerReads clubs, TradeOrderReads orders,
                     MemberOrders members, TradeOrderAdministration writes, OrderFinanceReads finance,
                     OrderReceivables receivables, FinanceLedgers ledgers, OrderSupplyReads supply,
                     OrderAfterSaleReads afterSales, CosObjectStorage images, AdminOrderIdempotency retries,
                     PaymentTerms terms, OrderContractReads contracts, OrderOperatingPolicy policy,
                     SalesReturns refunds, ObjectProvider<OrderFulfillment> fulfillment, TradeOrderRefunds progress,
                     MiniOrderSignatures signatures, InvoiceEligibility invoiceEligibility,
                     @Value("${mall.finance.refund.cancellation.enabled:false}") boolean paidCancellationEnabled) {
        this.paidCancellationEnabled = paidCancellationEnabled;
        this.signatures = signatures;
        this.progress = progress;
        this.refunds = refunds;
        this.fulfillment = fulfillment;
        this.contracts = contracts;
        this.policy = policy;
        this.terms = terms;
        this.buyers = buyers;
        this.clubs = clubs;
        this.orders = orders;
        this.members = members;
        this.writes = writes;
        this.finance = finance;
        this.invoiceEligibility = invoiceEligibility;
        this.receivables = receivables;
        this.ledgers = ledgers;
        this.supply = supply;
        this.afterSales = afterSales;
        this.images = images;
        this.retries = retries;
    }

    /** 默认按本人编号。管理视图仅查当前有效负责人名下的门店，不能传任意用户编号。 */
    public PageResponse<MiniOrderSummary> page(long buyerId, boolean managed, String clubCode, String keyword,
            OrderSettlementMode mode, OrderPaymentStatus payment, OrderFulfillmentStatus status, int page, int size) {
        PageResponse.validate(page, size);
        if (keyword != null && keyword.length() > 100) {
            throw BizException.badRequest("keyword", "订单号关键字不能超过 100 个字符");
        }
        if (clubCode != null && (clubCode.isBlank() || clubCode.length() > 64)) {
            throw BizException.badRequest("clubCode", "俱乐部编码不能为空且不能超过 64 个字符");
        }
        var buyer = buyer(buyerId);
        var codes = managed ? managedClubs(buyer) : List.<String>of();
        if (clubCode != null) {
            if (!managed || !codes.contains(clubCode)) throw BizException.forbidden("仅负责人可按所负责的门店查询");
            codes = List.of(clubCode);
        }
        var filters = new OrderReadFilters(keyword == null || keyword.isBlank() ? null : keyword.strip(),
                List.of(), List.of(), mode, status, payment, null, null, null, null);
        long offset = (long) (page - 1) * size;
        long count = 0;
        var matches = new ArrayList<OrderPaymentMatch>(size);
        var today = LocalDate.now(BEIJING);
        var pending = mode == OrderSettlementMode.CREDIT && payment == OrderPaymentStatus.UNPAID
                ? new MiniPendingCreditPage(offset, size, today) : null;
        if (payment == null) {
            var current = members.page(managed ? null : buyer.userNo(), codes, filters, offset, size);
            count = current.total();
            matches.addAll(OrderPaymentMatch.matches(finance, filters, current.items()));
        } else {
            // 需要财务事实判定的支付筛选，仍须先筛选再分页，避免漏掉其他批次的匹配订单。
            OrderPaymentCandidate cursor = null;
            while (true) {
                var batch = members.candidates(managed ? null : buyer.userNo(), codes, filters,
                        cursor == null ? null : cursor.createdAt(), cursor == null ? 0 : cursor.id(), BATCH);
                for (var row : OrderPaymentMatch.matches(finance, filters, batch)) {
                    if (pending != null) pending.add(row);
                    else if (count >= offset && matches.size() < size) matches.add(row);
                    count++;
                }
                if (batch.size() < BATCH) break;
                cursor = batch.getLast();
            }
            if (pending != null) matches.addAll(pending.rows());
        }
        if (matches.isEmpty()) return PageResponse.of(List.of(), count, page, size);
        var numbers = matches.stream().collect(Collectors.toMap(m -> m.order().id(), m -> m.order().orderNo()));
        var goods = orders.goods(List.copyOf(numbers.keySet())).stream()
                .collect(Collectors.toMap(OrderGoodsSummary::orderId, Function.identity()));
        var invoices = finance.invoices(numbers).stream()
                .collect(Collectors.toMap(OrderInvoiceRead::orderId, Function.identity(), (a, b) -> a));
        var heads = orders.heads(List.copyOf(numbers.values())).stream().collect(Collectors.toMap(OrderHead::id, Function.identity()));
        // 只在当前授权页批量核对待还款订单，缺合同、已有渠道到账或退款异常时不催收。
        var pendingBills = matches.stream().filter(m -> m.order().settlementMode() == OrderSettlementMode.CREDIT
                        && m.status() == OrderPaymentStatus.UNPAID && m.order().paymentStage() == OrderPaymentStage.RELEASED)
                .collect(Collectors.toMap(m -> m.order().id(), m -> m.order().orderNo()));
        int remindDays = pendingBills.isEmpty() ? 0 : terms.checkoutPolicy(false).remindDays();
        var agreements = agreements(pendingBills);
        var warnings = OrderPaymentWarnings.onPage(finance, ledgers, pendingBills);
        var result = matches.stream().map(m -> {
            var head = heads.get(m.order().id());
            boolean remindable = pendingBills.containsKey(head.id())
                    && warnings.describe(head, m.status().name(), m.receivable(), agreements) == null;
            return summary(buyer, head, goods.get(head.id()), m.status(), m.receivable(), invoices.get(head.id()),
                    remindable ? remindDays : null, today);
        }).toList();
        return PageResponse.of(result, count, page, size);
    }

    private Map<Long, OrderAgreementFact> agreements(Map<Long, String> scope) {
        return scope.isEmpty() ? Map.of() : contracts.agreementsOnPage(scope).stream()
                .collect(Collectors.toMap(OrderAgreementFact::orderId, Function.identity()));
    }

    private static MiniOrderSummary summary(CheckoutBuyer buyer, OrderHead head, OrderGoodsSummary goods,
                                         OrderPaymentStatus payment, OrderReceivableFact bill, OrderInvoiceRead invoice,
                                         Integer remindDays, LocalDate today) {
        Boolean released = head.settlementMode() == OrderSettlementMode.CREDIT
                ? head.paymentStage() == OrderPaymentStage.RELEASED : null;
        BigDecimal outstanding = Boolean.TRUE.equals(released) && bill != null
                && CreditEvidence.matchesBill(head, bill.clubCode(), bill.receivableAmount(),
                        bill.receivableAmount().subtract(bill.adjustedAmount())) ? outstandingAmount(bill) : null;
        // 已放行、有明确剩余应收的账期单才展示提醒。已过期的订单交由逾期预警处理。
        LocalDate remindDate = null;
        if (remindDays != null && outstanding != null && outstanding.signum() > 0 && bill.dueDate() != null
                && payment == OrderPaymentStatus.UNPAID && head.workflowStatus() != OrderWorkflowStatus.CLOSED
                && head.workflowStatus() != OrderWorkflowStatus.CANCELLED && head.workflowStatus() != OrderWorkflowStatus.PENDING_PAY
                && head.workflowStatus() != OrderWorkflowStatus.PENDING_SIGN) {
            var orderDate = utc(head.createdAt()).atZone(BEIJING).toLocalDate();
            var first = bill.dueDate().minusDays(remindDays);
            remindDate = first.isBefore(orderDate) ? orderDate : first;
        }
        boolean reminderDue = remindDate != null && !today.isBefore(remindDate) && !today.isAfter(bill.dueDate());
        return new MiniOrderSummary(head.orderNo(), head.version(), head.clubCode(), buyer.userNo().equals(head.userNo()),
                utc(head.createdAt()), head.settlementMode(), payment, head.displayStatus(),
                invoice == null ? InvoiceStatus.NOT_APPLIED : invoice.status(), head.payableAmount(),
                bill == null ? null : bill.dueDate(), utc(head.payExpireAt()), goods == null ? null : goods.productName(),
                goods == null ? 0 : goods.quantity(), goods == null ? 0 : goods.lineCount(),
                head.termCode(), head.creditDays(), released, outstanding,
                payment == OrderPaymentStatus.PAID && outstanding != null && outstanding.signum() == 0 ? utc(bill.settledAt()) : null,
                remindDate == null ? null : remindDays, remindDate, reminderDue, head.pricingVersion(),
                OrderOperatingPolicy.discountSource(head));
    }

    /** 历史部分核销只展示剩余金额。状态与余额矛盾时不向会员展示错误的应还数。 */
    static BigDecimal outstandingAmount(OrderReceivableFact bill) {
        if (bill == null || bill.adjustedAmount().signum() < 0 || bill.receivedAmount().signum() < 0) return null;
        var due = bill.receivableAmount().subtract(bill.adjustedAmount());
        if (OrderPaymentMatch.fullyReduced(bill, bill.receivableAmount())) return due;
        if (due.signum() <= 0) return null;
        var balance = due.subtract(bill.receivedAmount());
        return switch (bill.status()) {
            case "PAID" -> balance.signum() == 0 ? balance : null;
            case "OPEN" -> bill.receivedAmount().signum() == 0 ? balance : null;
            case "PARTIAL_PAID" -> balance.signum() > 0 && bill.receivedAmount().signum() > 0 ? balance : null;
            default -> null;
        };
    }

    /** 只使用成交时的商品行、默认仓和地址。负责人代查不下发他人收货地址或发票原件。 */
    public MiniOrderDetail detail(long buyerId, String no) {
        var buyer = buyer(buyerId);
        var order = visible(buyer, no);
        var key = Map.of(order.id(), no);
        var invoice = finance.invoices(key).stream().findFirst().orElse(null);
        var bill = finance.receivablesOnPage(key).stream().findFirst().orElse(null);
        boolean paid = order.settlementMode() == OrderSettlementMode.CASH && OrderPaymentMatch.matchesCash(order, finance.cashPayment(no));
        var payment = OrderPaymentMatch.paymentStatus(order.settlementMode(), order.paymentStage(), order.paidAt(), paid, bill, order.payableAmount());
        boolean credit = order.settlementMode() == OrderSettlementMode.CREDIT;
        var warnings = OrderPaymentWarnings.onPage(finance, ledgers, key);
        var signed = credit ? agreements(key) : Map.<Long, OrderAgreementFact>of();
        var warning = warnings.describe(order, payment.name(), bill, signed);
        var summary = summary(buyer, order, orders.goods(List.of(order.id())).stream().findFirst().orElse(null),
                payment, bill, invoice, credit && warning == null && payment == OrderPaymentStatus.UNPAID
                        ? terms.checkoutPolicy(false).remindDays() : null, LocalDate.now(BEIJING));
        var sales = afterSales.byOrder(no).stream().filter(row -> row.orderItemId() != null)
                .collect(Collectors.groupingBy(row -> new OrderLineKey(row.itemKind(), row.orderItemId())));
        var lines = orders.lines(order.id()).stream().map(line -> new MiniOrderDetail.Item(Long.toString(line.id()),
                line.itemKind(), line.saleProductNo(), line.skuCode(), line.productName(), line.skuSpec(),
                line.coverFileKey() == null ? null : images.publicImageUrl(line.coverFileKey()).orElse(null),
                line.saleUnit(), line.saleQuantity(), line.saleUnitPrice(), line.quantity(), line.shippedQty(),
                line.acceptedQty(), line.subtotal(), ManageOrderQueries.lineStatus(order, line,
                        sales.getOrDefault(new OrderLineKey(line.itemKind(), line.id()), List.of())),
                line.defaultWarehouseCode(), line.packQty(), line.baseUnitSnapshot(), line.categoryNameSnapshot())).toList();
        boolean confirmed = warnings.confirmed().containsKey(order.orderNo());
        boolean eligible = summary.mine() && invoice == null && invoiceEligibility.preview(order,
                !afterSales.pendingOrders(key).isEmpty(), warnings.confirmed().get(no),
                warnings.payments().getOrDefault(no, List.of()), signed, warnings.refunds().get(order.id()), bill).reason() == null;
        var refund = progress.find(no);
        return new MiniOrderDetail(summary, order.goodsAmount(), order.discountAmount(), order.freightAmount(),
                summary.mine() ? address(order.id()) : null, lines, shipments(order, summary.mine()), confirmed,
                summary.mine() && invoice != null ? invoice.requestNo() : null, eligible,
                summary.mine() && (cancellable(order) || stoppable(order, false)), summary.mine() && canRemind(order),
                refund == null ? null : refund.status(), refund == null ? null : refund.refunding(),
                refund == null ? null : refund.refunded());
    }

    private OrderAddress address(long id) {
        var address = orders.address(id);
        if (address == null) return null;
        String phone = address.receiverPhone();
        String masked = phone != null && phone.matches("[0-9]{11}") ? phone.substring(0, 3) + "****" + phone.substring(7) : "****";
        return new OrderAddress(address.receiverName(), masked, address.provinceCode(), address.cityCode(),
                address.districtCode(), address.detailAddress());
    }

    /** 物流按运单号合并签收事实，未出库不虚构轨迹。 */
    public List<MiniOrderDetail.Shipment> logistics(long buyerId, String no) {
        var actor = buyer(buyerId);
        var order = visible(actor, no);
        return shipments(order, actor.userNo().equals(order.userNo()));
    }

    private List<MiniOrderDetail.Shipment> shipments(OrderHead order, boolean mine) {
        var accepted = new HashMap<String, Instant>();
        for (var row : orders.acceptances(order.id())) {
            if (row.shipmentNo() != null && row.acceptedAt() != null) accepted.put(row.shipmentNo(), utc(row.acceptedAt()));
        }
        var shipments = supply.shipments(order.orderNo());
        var pending = mine ? signatures.pending(order, shipments) : Map.<String, List<MiniOrderDetail.ShipmentLine>>of();
        return shipments.stream().map(s -> new MiniOrderDetail.Shipment(s.shipmentNo(),
                s.warehouseName(), s.deliveryMode(), s.carrierName(), s.trackingNo(), s.status(), utc(s.shippedAt()),
                accepted.get(s.shipmentNo()), pending.containsKey(s.shipmentNo()),
                pending.getOrDefault(s.shipmentNo(), List.of()))).toList();
    }

    /** 本人订单按原版本串行操作。撤单与仓储停发、原路退款任务共用事务，支付服务单独回传结果。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void act(long buyerId, String no, long version, String key, boolean cancel) {
        ManageOrderOperations.requireOrderNumber(no);
        if (version < 1) throw BizException.badRequest("version", "订单版本号无效，请刷新订单后重试");
        var buyer = buyer(buyerId);
        retries.run(buyerId, cancel ? "MINI_CANCEL" : "MINI_REMIND", key,
                List.of(no, version, buyer.userNo()), Boolean.class, () -> {
                    if (writes.lockOrder(no) == null) throw unavailable();
                    var head = orders.find(no);
                    if (head == null || !no.equals(head.orderNo()) || !buyer.userNo().equals(head.userNo())) throw unavailable();
                    if (head.version() != version) throw BizException.stateConflict("订单已变更，请刷新后重试");
                    boolean paidCancel = cancel && head.workflowStatus() == OrderWorkflowStatus.TO_SHIP;
                    if (paidCancel) {
                        if (!paidCancellationEnabled && head.settlementMode() == OrderSettlementMode.CASH) {
                            throw BizException.stateConflict("原路退款服务暂不可用，订单未取消");
                        }
                        if (!stoppable(head, true)) {
                            throw BizException.stateConflict("请核对原支付、开票、售后及仓储状态，已出库不可整单取消");
                        }
                    } else if (cancel) {
                        if (!cancellable(head)) throw BizException.stateConflict("该现金订单已发起支付或履约，不能直接取消");
                        receivables.close(no, head.clubCode(), head.payableAmount(), null);
                    } else if (!canRemind(head)) {
                        throw BizException.stateConflict("仅待出库或部分出库的订单可以提醒发货");
                    }
                    members.record(no, version, buyer.userNo(), buyerId, head.workflowStatus(), cancel);
                    if (paidCancel) refunds.refundCancellation(no);
                    return true;
                });
    }

    private boolean stoppable(OrderHead head, boolean stop) {
        // 退款任务尚无渠道消费者时不能向买家承诺撤单，也不能释放仓储预占。
        if (!paidCancellationEnabled || !refunds.canCancelPaid(head, stop)) return false;
        var no = head.orderNo();
        var warehouse = fulfillment.getIfAvailable();
        if (warehouse == null || !supply.shipments(no).isEmpty()) return false;
        var lines = orders.lines(head.id());
        if (lines.stream().noneMatch(l -> "SALE".equals(l.itemKind()))
                || lines.stream().anyMatch(l -> l.quantity() <= 0 || l.shippedQty() != 0 || l.acceptedQty() != 0)) return false;
        var progress = warehouse.getFulfillmentProgress(no);
        if (progress == null || !no.equals(progress.orderNo()) || progress.lines() == null
                || progress.lines().stream().anyMatch(l -> l.shippedQty() != 0)) return false;
        // 未接单时与补推共用订单锁，取消后待推查询不再命中。已接单需由仓库在同一事务释放预占。
        if (progress.stage() == OrderFulfillment.Stage.NOT_STARTED) return progress.lines().isEmpty();
        if (progress.stage() != OrderFulfillment.Stage.WAITING_STOCK
                && progress.stage() != OrderFulfillment.Stage.READY_TO_SHIP) return false;
        if (progress.lines().isEmpty()) return false;
        if (stop) {
            warehouse.cancelFulfillment(new OrderFulfillment.Cancel(no, "cancel-" + no, "下单人撤销未发货现金订单"));
            var stopped = warehouse.getFulfillmentProgress(no);
            if (stopped == null || !no.equals(stopped.orderNo()) || stopped.stage() != OrderFulfillment.Stage.CANCELLED) {
                throw BizException.stateConflict("仓储未确认停发，取消未生效");
            }
        }
        return true;
    }

    private boolean cancellable(OrderHead head) {
        if (head.workflowStatus() != OrderWorkflowStatus.PENDING_PAY || head.paidAt() != null
                || head.settlementMode() != OrderSettlementMode.CASH) return false;
        return policy.activityOrders(Map.of(head.id(), head.orderNo())).isEmpty();
    }

    private static boolean canRemind(OrderHead head) {
        return head.workflowStatus() == OrderWorkflowStatus.TO_SHIP || head.workflowStatus() == OrderWorkflowStatus.PARTIAL_SHIPPED;
    }

    private OrderHead visible(CheckoutBuyer buyer, String no) {
        ManageOrderOperations.requireOrderNumber(no);
        var head = orders.find(no);
        if (head != null && no.equals(head.orderNo()) && (buyer.userNo().equals(head.userNo())
                || head.clubCode() != null && managedClubs(buyer).contains(head.clubCode()))) return head;
        throw unavailable();
    }

    private static BizException unavailable() {
        return BizException.notFound("订单不存在或不可见");
    }

    private CheckoutBuyer buyer(long id) {
        var buyer = buyers.findActiveBuyer(id);
        if (buyer == null || buyer.userNo() == null || buyer.userNo().isBlank()) throw BizException.forbidden("会员信息不可用，请重新登录或联系客服");
        return buyer;
    }

    private List<String> managedClubs(CheckoutBuyer buyer) {
        if (buyer.phoneVerifiedAt() == null || buyer.verifiedPhone() == null) return List.of();
        return clubs.purchaseClubs(buyer.userId(), buyer.verifiedPhone()).stream()
                .filter(c -> "OWNER".equals(c.purchaseRole())).map(CheckoutClubOption::clubCode).distinct().toList();
    }

    private static Instant utc(LocalDateTime time) {
        return time == null ? null : time.toInstant(ZoneOffset.UTC);
    }
}
