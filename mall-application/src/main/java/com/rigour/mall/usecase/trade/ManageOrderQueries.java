package com.rigour.mall.usecase.trade;

import com.rigour.mall.trade.api.TradeError;
import com.rigour.mall.usecase.aftersale.AfterSaleAccess;
import com.rigour.mall.usecase.aftersale.AfterSaleQueries;
import com.rigour.mall.aftersale.api.AfterSaleCases;
import com.rigour.mall.aftersale.api.OrderAfterSaleRead;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import com.rigour.mall.aftersale.api.OrderAfterSaleReads;
import com.rigour.mall.catalog.api.OrderCatalogReads;
import com.rigour.mall.catalog.api.OrderCatalogReference;
import com.rigour.mall.catalog.api.cash.CashOrderRule;
import com.rigour.mall.contract.api.OrderAgreementFact;
import com.rigour.mall.contract.api.OrderContractReads;
import com.rigour.mall.customer.api.OrderClubIdentity;
import com.rigour.mall.customer.api.OrderClubReads;
import com.rigour.mall.finance.api.InvoiceStatus;
import com.rigour.mall.finance.api.ledger.FinanceLedgers;
import com.rigour.mall.finance.api.OrderCollectionsRead;
import com.rigour.mall.finance.api.OrderFinanceReads;
import com.rigour.mall.finance.api.OrderRefundSummary;
import com.rigour.mall.finance.api.OrderInvoiceRead;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.identity.api.OrderBuyerIdentity;
import com.rigour.mall.identity.api.OrderDisplayName;
import com.rigour.mall.identity.api.OrderIdentityReads;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.identity.api.StaffPlatform.Scope;
import com.rigour.mall.integration.cos.CosObjectStorage;
import com.rigour.mall.supply.api.OrderDeliveryLine;
import com.rigour.mall.supply.api.OrderDeliveryShipment;
import com.rigour.mall.supply.api.OrderSupplierLabel;
import com.rigour.mall.supply.api.OrderSupplyReads;
import com.rigour.mall.supply.api.DispatchWarehouse;
import com.rigour.mall.supply.api.OrderWarehouseTask;
import com.rigour.mall.trade.api.OrderDefaultWarehouse;
import com.rigour.mall.trade.api.TradeOrderReads.DeliveryReceipt;
import com.rigour.mall.trade.api.OrderFulfillmentStatus;
import com.rigour.mall.usecase.finance.InvoiceEligibility;
import com.rigour.mall.trade.api.OrderPaymentCandidate;
import com.rigour.mall.trade.api.OrderGoodsSummary;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderItemStatus;
import com.rigour.mall.trade.api.OrderPriceEvent;
import com.rigour.mall.trade.api.OrderReadEvent;
import com.rigour.mall.trade.api.OrderReadFilters;
import com.rigour.mall.trade.api.OrderReadLine;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.usecase.finance.returns.ReturnGiftReviews;
import com.rigour.mall.trade.api.TradeOrderRefunds;
import com.rigour.mall.usecase.trade.view.OrderAfterSale;
import com.rigour.mall.usecase.trade.view.OrderAmounts;
import com.rigour.mall.usecase.trade.view.OrderDetail;
import com.rigour.mall.usecase.trade.view.OrderDiscountChange;
import com.rigour.mall.usecase.trade.view.OrderDiscountInfo;
import com.rigour.mall.usecase.trade.view.OrderFileReference;
import com.rigour.mall.usecase.trade.view.OrderGoods;
import com.rigour.mall.usecase.trade.view.OrderInvoice;
import com.rigour.mall.usecase.trade.view.OrderItemView;
import com.rigour.mall.usecase.trade.view.OrderItemView.OrderSaleSnapshot;
import com.rigour.mall.usecase.trade.view.OrderListPage;
import com.rigour.mall.usecase.trade.view.OrderListRow;
import com.rigour.mall.usecase.trade.view.OrderListStats;
import com.rigour.mall.usecase.trade.view.OrderLogistics;
import com.rigour.mall.usecase.trade.view.OrderLogisticsLeg;
import com.rigour.mall.usecase.trade.view.OrderOverview;
import com.rigour.mall.usecase.trade.view.OrderParty;
import com.rigour.mall.usecase.trade.view.OrderPayment;
import com.rigour.mall.usecase.trade.view.OrderReceivableView;
import com.rigour.mall.usecase.trade.view.OrderStatusNodes;
import com.rigour.mall.usecase.trade.view.OrderTimelineNode;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 根据各领域只读接口组装运营后台订单列表和详情。 */
@Service
public class ManageOrderQueries {
    /** IAM 中订单列表页面采用全局授权。 */
    public static final String ORDERS = "orders";
    private static final int PAYMENT_BATCH_SIZE = 200;
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");
    private static final Pattern ORDER_NUMBER = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,31}");

    private static final Set<String> AFTER_SALE_PENDING = Set.of("PENDING_REVIEW", "APPROVED", "RETURNING", "INSPECTING");

    private final SystemDictionaries dictionaries;
    private final ReturnGiftReviews giftReviews;
    private final TradeOrderReads trade;
    private final OrderIdentityReads identity;
    private final OrderClubReads customer;
    private final OrderCatalogReads catalog;
    private final OrderSupplyReads supply;
    private final OrderFulfillmentQuery fulfillment;
    private final OrderFinanceReads finance;
    private final TradeOrderRefunds refundProgress;
    private final InvoiceEligibility invoiceEligibility;
    private final FinanceLedgers ledgers;
    private final OrderAfterSaleReads afterSale;
    private final AfterSaleQueries saleQueries;
    private final AfterSaleCases cases;
    private final OrderContractReads contract;
    private final CosObjectStorage storage;
    private final OrderContractFiles files;
    private final OrderOperatingPolicy operations;
    private final TradeOrderAdministration administration;

    ManageOrderQueries(TradeOrderReads trade, OrderIdentityReads identity, OrderClubReads customer,
                       OrderCatalogReads catalog, OrderSupplyReads supply, OrderFinanceReads finance, FinanceLedgers ledgers,
                       OrderAfterSaleReads afterSale, OrderContractReads contract, CosObjectStorage storage,
                       OrderOperatingPolicy operations, TradeOrderAdministration administration, OrderContractFiles files,
                       SystemDictionaries dictionaries, OrderFulfillmentQuery fulfillment, InvoiceEligibility invoiceEligibility,
                       AfterSaleQueries saleQueries, AfterSaleCases cases, TradeOrderRefunds refundProgress,
                       ReturnGiftReviews giftReviews) {
        this.giftReviews = giftReviews;
        this.refundProgress = refundProgress;
        this.cases = cases;
        this.saleQueries = saleQueries;
        this.fulfillment = fulfillment;
        this.dictionaries = dictionaries;
        this.trade = trade;
        this.identity = identity;
        this.customer = customer;
        this.catalog = catalog;
        this.supply = supply;
        this.finance = finance;
        this.invoiceEligibility = invoiceEligibility;
        this.ledgers = ledgers;
        this.afterSale = afterSale;
        this.contract = contract;
        this.storage = storage;
        this.files = files;
        this.operations = operations;
        this.administration = administration;
    }

    /** 使用同一个订单筛选范围读取本页数据及汇总。 */
    @Transactional(readOnly = true)
    public OrderListPage list(Actor actor, OrderListCriteria request) {
        authorize(actor);
        PageResponse.validate(request.page(), request.size());
        if (request.afterSalePendingReview()) {
            AdminOrderPermissions.require(actor, AdminOrderPermissions.AFTER_SALE);
        }
        boolean reviewsVisible = AdminOrderPermissions.allowed(actor, AdminOrderPermissions.AFTER_SALE);
        long pendingReviews = 0;
        long involvedOrders = 0;
        Map<String, Integer> pageReviews = new java.util.HashMap<>();
        long offset = (long) (request.page() - 1) * request.size();
        var filters = filters(request);
        // 精确统计必须覆盖全部匹配单。仅保留目标页的结果，每批只查当前游标内的财务事实。
        var selected = new ArrayList<OrderPaymentMatch>(request.size());
        long total = 0;
        long waitingCash = 0;
        long waitingCredit = 0;
        long paidCash = 0;
        long paidCredit = 0;
        BigDecimal payable = BigDecimal.ZERO;
        OrderPaymentCandidate cursor = null;
        while (true) {
            var batch = trade.paymentCandidates(filters, cursor == null ? null : cursor.createdAt(),
                    cursor == null ? 0 : cursor.id(), PAYMENT_BATCH_SIZE);
            var matches = OrderPaymentMatch.matches(finance, filters, batch);
            var counts = reviewCounts(matches, reviewsVisible);
            for (var match : matches) {
                String orderNo = match.order().orderNo();
                int count = counts.getOrDefault(orderNo, 0);
                if (request.afterSalePendingReview() && count == 0) {
                    continue;
                }
                if (count > 0) {
                    pendingReviews += count;
                    involvedOrders++;
                }
                if (total >= offset && selected.size() < request.size()) {
                    selected.add(match);
                    if (reviewsVisible) pageReviews.put(orderNo, count);
                }
                total++;
                payable = payable.add(match.order().payableAmount());
                boolean credit = match.order().settlementMode() == OrderSettlementMode.CREDIT;
                switch (match.status()) {
                    case UNPAID -> {
                        if (credit) {
                            waitingCredit++;
                        } else {
                            waitingCash++;
                        }
                    }
                    case PAID -> {
                        if (credit) {
                            paidCredit++;
                        } else {
                            paidCash++;
                        }
                    }
                    case CANCELED -> { /* 仅计入全部订单。 */ }
                }
            }
            if (batch.size() < PAYMENT_BATCH_SIZE) {
                break;
            }
            cursor = batch.getLast();
        }
        var stats = new OrderListStats(total, payable, waitingCash + waitingCredit, paidCash + paidCredit,
                waitingCash, waitingCredit, paidCash, paidCredit, reviewsVisible ? pendingReviews : null,
                reviewsVisible ? involvedOrders : null);
        return new OrderListPage(stats, rows(actor, selected, pageReviews), total, request.page(), request.size());
    }

    /** 只批读当前已授权的候选订单。多仓多商品的同一张售后申请只计一次，不能以在办订单数代替待审单数。 */
    private Map<String, Integer> reviewCounts(List<OrderPaymentMatch> matches, boolean visible) {
        if (!visible || matches.isEmpty()) return Map.of();
        var numbers = matches.stream().map(match -> match.order().orderNo()).toList();
        return cases.items(numbers).stream().filter(item -> "PENDING_REVIEW".equals(item.status()))
                .collect(Collectors.groupingBy(AfterSaleCases.Item::orderNo, Collectors.mapping(
                        AfterSaleCases.Item::no, Collectors.collectingAndThen(Collectors.toSet(), Set::size))));
    }

    OrderReadFilters filters(OrderListCriteria request) {
        if (request.keyword() != null && request.keyword().length() > 100) {
            throw TradeError.ORDER_KEYWORD_TOO_LONG.field("keyword");
        }
        String keyword = request.keyword() == null || request.keyword().isBlank() ? null : request.keyword().strip();
        List<String> buyers = keyword == null ? List.of() : identity.matchBuyerKeys(keyword);
        List<String> clubs = keyword == null ? List.of() : customer.matchClubKeys(keyword);
        return new OrderReadFilters(keyword,
                buyers, clubs,
                request.settlementMode(), request.displayStatus(), request.paymentStatus(),
                request.collectionGroup(), request.paymentStage(),
                request.orderDate() == null ? null : LocalDateTime.ofInstant(
                        request.orderDate().atStartOfDay(BUSINESS_ZONE).toInstant(), ZoneOffset.UTC),
                request.orderDate() == null ? null : LocalDateTime.ofInstant(
                        request.orderDate().plusDays(1).atStartOfDay(BUSINESS_ZONE).toInstant(), ZoneOffset.UTC));
    }

    /** 独立短事务读取一批导出候选，按筛选前的订单游标推进。 */
    @Transactional(readOnly = true)
    public OrderExportBatch exportBatch(Actor actor, OrderReadFilters filters, boolean reviewOnly,
                                       LocalDateTime before, long beforeId) {
        AdminOrderPermissions.require(actor, AdminOrderPermissions.EXPORT);
        if (reviewOnly) AdminOrderPermissions.require(actor, AdminOrderPermissions.AFTER_SALE);
        var batch = trade.paymentCandidates(filters, before, beforeId, 100);
        if (batch.isEmpty()) {
            return new OrderExportBatch(List.of(), before, beforeId, false);
        }
        var matches = OrderPaymentMatch.matches(finance, filters, batch);
        var counts = reviewCounts(matches, reviewOnly);
        if (reviewOnly) {
            matches = matches.stream().filter(m -> counts.containsKey(m.order().orderNo())).toList();
        }
        return new OrderExportBatch(rows(actor, matches, counts),
                batch.getLast().createdAt(), batch.getLast().id(), batch.size() == 100);
    }

    private List<OrderListRow> rows(Actor actor, List<OrderPaymentMatch> matches,
                                    Map<String, Integer> counts) {
        if (matches.isEmpty()) {
            return List.of();
        }
        var payments = index(matches, match -> match.order().orderNo());
        var orders = trade.heads(matches.stream().map(match -> match.order().orderNo()).toList());
        var ids = orders.stream().map(OrderHead::id).toList();
        var buyers = buyers(orders);
        var clubs = clubs(orders);
        var goods = index(trade.goods(ids), OrderGoodsSummary::orderId);
        var units = dictionaries.productUnits();
        var references = references(goods.values(), row -> row.baseUnitSnapshot() == null ? row.skuCode() : null);
        var numbers = orders.stream().collect(Collectors.toMap(OrderHead::id, OrderHead::orderNo));
        var invoices = index(finance.invoices(numbers), OrderInvoiceRead::orderId);
        var reversed = invoiceEligibility.reversedOrders(List.copyOf(numbers.values()));
        var tasks = supply.tasks(numbers).stream().filter(task -> task.warehouseName() != null && !task.warehouseName().isBlank())
                .collect(Collectors.groupingBy(OrderWarehouseTask::orderId));
        var assigned = tasks.keySet().stream().map(numbers::get).collect(Collectors.toSet());
        // 一个仓先接单不能遮住其他仓。已有实际任务的订单，只追加还没发完的默认仓。
        var defaults = trade.defaultWarehouses(List.copyOf(numbers.values())).stream()
                .filter(w -> w.pending() || !assigned.contains(w.orderNo())).toList();
        var warehouseLabels = warehouseLabels(dispatchWarehouses(defaults.stream().map(OrderDefaultWarehouse::warehouseCode).toList()));
        var defaultsByOrder = defaults.stream().collect(Collectors.groupingBy(OrderDefaultWarehouse::orderNo,
                Collectors.mapping(w -> warehouseLabels.getOrDefault(w.warehouseCode(), w.warehouseCode()), Collectors.toList())));
        var creditOrders = orders.stream().filter(row -> row.settlementMode() == OrderSettlementMode.CREDIT)
                .collect(Collectors.toMap(OrderHead::id, OrderHead::orderNo));
        var agreements = creditOrders.isEmpty() ? Map.<Long, OrderAgreementFact>of()
                : index(contract.agreementsOnPage(creditOrders), OrderAgreementFact::orderId);
        var warnings = OrderPaymentWarnings.onPage(finance, ledgers, numbers);
        var candidates = orders.stream().filter(row -> row.settlementMode() == OrderSettlementMode.CASH && row.paidAt() == null)
                .collect(Collectors.toMap(OrderHead::id, OrderHead::orderNo));
        var review = operations.review(actor, candidates);
        Instant now = Instant.now();
        var rules = candidates.isEmpty() ? List.<CashOrderRule>of()
                : operations.activeRules(actor, now, false);
        return orders.stream().map(row -> {
            var first = goods.get(row.id());
            var buyer = buyers.get(row);
            var club = clubs.get(row);
            var category = first == null ? null : references.get(first);
            String status = enumName(row.displayStatus());
            boolean related = review.blocksDeletion(row.id());
            var discount = operations.discount(actor, row, review, rules, now);
            var payment = payments.get(row.orderNo());
            var receivable = payment.receivable();
            var invoice = invoices.get(row.id());
            var agreement = agreements.get(row.id());
            var dueDate = receivable != null && receivable.dueDate() != null ? receivable.dueDate()
                    : agreement == null || "VOID".equals(agreement.status()) ? null : agreement.dueDate();
            return new OrderListRow(row.orderNo(), utc(row.createdAt()), club == null ? null : club.name(),
                    buyer == null ? null : buyer.displayName(),
                    first == null ? new OrderGoods(null, 0, null, null, 0)
                            : new OrderGoods(first.productName(), first.quantity(),
                                    units.base(first.lineCount() != 1 ? "件" : first.baseUnitSnapshot() != null
                                            ? first.baseUnitSnapshot() : category == null ? "件" : category.baseUnit()),
                                    category == null ? first.categoryNameSnapshot() : category.categoryName(), first.lineCount()),
                    row.goodsAmount(), row.settlementMode().name(), discountBps(row), OrderOperatingPolicy.discountSource(row),
                    row.payableAmount(), warehouses(tasks.getOrDefault(row.id(), List.of()),
                            defaultsByOrder.getOrDefault(row.orderNo(), List.of())), status,
                    invoice != null ? invoice.status() : reversed.contains(row.orderNo())
                            ? InvoiceStatus.ISSUED : InvoiceStatus.NOT_APPLIED,
                    operations.actions(actor, row, related, discount), row.version(), row.displayStatus(),
                    utc(row.closedAt()),
                    payment.status().name(), enumName(row.paymentStage()), row.termCode(), row.creditDays(), dueDate,
                    counts.get(row.orderNo()), warnings.describe(row, payment.status().name(), receivable, agreements));
        }).toList();
    }

    /** 读取一笔可见订单及其真实履约、款项和服务记录。 */
    @Transactional(readOnly = true)
    public OrderDetail detail(Actor actor, String orderNo, String focusAfterSaleNo) {
        authorize(actor);
        if (orderNo == null || !ORDER_NUMBER.matcher(orderNo).matches()) {
            throw TradeError.ORDER_NUMBER_FORMAT_INVALID.field("orderNo");
        }
        if (focusAfterSaleNo != null && !ORDER_NUMBER.matcher(focusAfterSaleNo).matches()) {
            throw TradeError.AFTERSALE_NUMBER_INVALID.field("focusAfterSaleNo");
        }
        var order = trade.find(orderNo);
        if (order == null) {
            throw TradeError.ORDER_NOT_FOUND.exception();
        }
        long id = order.id();
        var orderKey = Map.of(id, order.orderNo());
        var relatedAfterSales = afterSale.byOrder(order.orderNo());
        if (focusAfterSaleNo != null && relatedAfterSales.stream()
                .noneMatch(record -> record.afterSaleNo().equals(focusAfterSaleNo))) {
            throw TradeError.AFTERSALE_NOT_FOUND.exception();
        }

        var party = party(order);
        var lines = trade.lines(id);
        var itemsById = index(lines, line -> new OrderLineKey(line.itemKind(), line.id()));
        var actions = relatedAfterSales.isEmpty() ? Map.<String, List<String>>of()
                : saleQueries.summary(AfterSaleAccess.admin(actor, null), order);
        var shipping = actions.isEmpty() ? List.<OrderAfterSaleReads.ShippingEvent>of()
                : afterSale.shipping(order.orderNo(), order.userNo());
        var requests = afterSaleViews(relatedAfterSales, itemsById, actions, shipping);
        var pendingAfterSale = relatedAfterSales.stream().anyMatch(record -> AFTER_SALE_PENDING.contains(record.status()));
        var tasks = supply.tasks(orderKey);
        var shipments = supply.shipments(order.orderNo());
        var shipmentLines = supply.shipmentLines(order.orderNo());
        var progress = fulfillment.read(order.orderNo(), id, lines);
        var locations = dispatchWarehouses(Stream.concat(lines.stream().map(OrderReadLine::defaultWarehouseCode),
                        progress == null ? Stream.empty() : progress.warehouseCodes())
                .filter(Objects::nonNull).distinct().sorted().toList());
        var labels = warehouseLabels(locations);
        var display = new OrderDetailLabels(dictionaries.orderDetailLabels());
        // 单号仍限全局备货权限。只有本单存在加急行时才一次性核实各目标详情的查看范围。
        boolean canViewPlans = AdminOrderPermissions.allowed(actor, "stockPlans");
        var fulfillmentView = progress == null ? null : progress.view(labels, display, canViewPlans,
                canViewPlans && progress.hasUrgentPlans() ? fulfillment.readLinks(actor, order.orderNo()) : List.of());
        var items = lineViews(order, lines, shipments, shipmentLines, relatedAfterSales, focusAfterSaleNo, labels, display);
        var names = items.stream().flatMap(item -> item.warehouseNames().stream()).distinct().toList();
        var logistics = logistics(order, party, lines, tasks, shipments, trade.deliveryReceipts(List.of(order.orderNo())), names, locations, display);
        var receipts = finance.collections(order.orderNo());
        var cash = order.settlementMode() == OrderSettlementMode.CASH ? finance.cashPayment(order.orderNo()) : null;

        var invoice = finance.invoices(orderKey).stream().findFirst().orElse(null);
        var agreement = order.settlementMode() == OrderSettlementMode.CREDIT ? contract.agreement(order.orderNo()) : null;
        var receivable = finance.receivablesOnPage(orderKey).stream().findFirst().orElse(null);
        String paymentStatus = OrderPaymentMatch.paymentStatus(order.settlementMode(), order.paymentStage(), order.paidAt(),
                OrderPaymentMatch.matchesCash(order, cash), receivable, order.payableAmount()).name();
        boolean hasCashRecord = cash != null;
        // 异常流水只留在渠道对账中，不作为本单实收或支付时间。
        if (!"PAID".equals(paymentStatus)) cash = null;

        BigDecimal received = receipts == null ? (cash == null ? null : cash.paidAmount()) : receipts.receivedAmount();
        Instant due = receipts != null && receipts.dueDate() != null
                ? receipts.dueDate().atStartOfDay(BUSINESS_ZONE).toInstant()
                : agreement != null && agreement.dueDate() != null
                        ? agreement.dueDate().atStartOfDay(BUSINESS_ZONE).toInstant() : utc(order.payExpireAt());
        var warnings = OrderPaymentWarnings.onPage(finance, ledgers, orderKey);
        boolean confirmed = warnings.confirmed().containsKey(order.orderNo());
        // 未付款超时后原应收已关闭，不能用应付减零重新生成欠款。
        boolean expiredUnpaid = receipts == null && receivable == null && !hasCashRecord
                && warnings.confirmedUnpaidTimeout(order);
        if (expiredUnpaid) received = BigDecimal.ZERO;
        BigDecimal outstanding = expiredUnpaid ? BigDecimal.ZERO : remaining(order, receipts, received);
        Instant paidAt = null;
        if ("PAID".equals(paymentStatus) && confirmed) {
            if (OrderPaymentMatch.matchesCash(order, cash)) paidAt = utc(cash.paidAt());
            if (order.settlementMode() == OrderSettlementMode.CREDIT && receivable != null) {
                paidAt = utc(receivable.settledAt());
            }
        }
        var agreements = order.settlementMode() == OrderSettlementMode.CREDIT
                ? index(contract.agreementsOnPage(orderKey), OrderAgreementFact::orderId)
                : Map.<Long, OrderAgreementFact>of();
        var assessment = warnings.assess(order, paymentStatus, receivable, agreements);
        var warning = assessment.warning();
        var collected = receivable == null ? received : receivable.receivedAmount();
        var original = assessment.originalPayment();
        // 有退款时，原支付还需与详情的实收一致，避免异常账款显示推算的净实收。
        boolean reconciled = original != null && collected != null && original.compareTo(collected) == 0;
        var payment = payment(order.orderNo(), paymentStatus,
                confirmed ? "CONFIRMED" : "NOT_CONFIRMED", due, paidAt, requests, warnings.refunds().get(id),
                reconciled || !warnings.refunds().containsKey(id) ? collected : null);
        var decision = invoice != null ? null : invoiceEligibility.preview(order, pendingAfterSale,
                warnings.confirmed().get(order.orderNo()), warnings.payments().getOrDefault(order.orderNo(), List.of()),
                agreements, warnings.refunds().get(order.id()), receivable);
        var invoiceView = invoiceView(invoice, decision, invoice == null
                && invoiceEligibility.reversedOrders(List.of(order.orderNo())).contains(order.orderNo()));
        String status = enumName(order.displayStatus());
        var review = operations.review(actor, orderKey);
        boolean related = review.blocksDeletion(id);
        Instant now = Instant.now();
        var discount = operations.discount(actor, order, review, operations.activeRules(actor, now, false), now);
        var events = trade.events(id);
        // 无销售调价授权的查看者不读取内部调整原因、确认人和规则快照。
        var prices = AdminOrderPermissions.allowed(actor, AdminOrderPermissions.ADJUST)
                ? administration.priceEvents(id) : List.<OrderPriceEvent>of();
        var staff = eventStaff(events, prices);
        discount = discountDetail(order, discount, prices, staff);
        var receivableView = receivable == null ? null : new OrderReceivableView(receivable.receivableNo(), receivable.status(),
                receivable.receivableAmount(), receivable.receivedAmount(), receivable.adjustedAmount(),
                receivable.receivableAmount().subtract(receivable.adjustedAmount()).subtract(receivable.receivedAmount()).max(BigDecimal.ZERO),
                receivable.dueDate() == null ? null : receivable.dueDate().atStartOfDay(BUSINESS_ZONE).toInstant());
        String sourceName = events.stream().anyMatch(OrderReadEvent::miniCheckout) ? "瑞盖体育商城小程序" : null;
        var summary = new OrderOverview(order.orderNo(), utc(order.createdAt()), sourceName, order.orderType(),
                display.label("trade_order_type", order.orderType()), status,
                order.settlementMode().name(), order.termCode(), order.creditDays(),
                operations.actions(actor, order, related, discount), order.version(),
                order.displayStatus(),
                utc(order.closedAt()),
                paymentStatus, enumName(order.paymentStage()), warning);
        var logs = timelineLogs(events, party, staff, display);
        var nodes = workflow(order, events, logs, requests, invoiceView, logistics, display,
                cash == null ? null : utc(cash.paidAt()), agreement == null ? null : utc(agreement.signedAt()));
        var allLogs = new ArrayList<>(logs);
        for (var event : prices) {
            allLogs.add(new OrderTimelineNode(display.label("trade_order_price_action",
                    "SALES_RESTORE".equals(event.source()) ? "SALES_RESTORE" : "SALES_ADJUST"),
                    "DONE", utc(event.createdAt()), event.reason(), employeeName(staff, event.actorId())));
        }
        allLogs.sort(Comparator.comparing(OrderTimelineNode::occurredAt, Comparator.nullsLast(Comparator.naturalOrder())));
        return new OrderDetail(summary, discount,
                nodes, party, items, new OrderAmounts(order.goodsAmount(), order.discountAmount(), order.freightAmount(),
                        received, order.payableAmount(), outstanding), logistics, fulfillmentView, payment, invoiceView, requests,
                List.copyOf(allLogs), giftReviews.read(order, lines), List.of(), agreement == null ? null
                        : files.signedContract(agreement.status(), agreement.signedPdfKey()), receivableView);
    }

    private OrderParty party(OrderHead order) {
        var buyer = buyers(List.of(order)).get(order);
        var club = clubs(List.of(order)).get(order);
        var address = trade.address(order.id());
        // 新订单读取成交手机号，老单只在没有快照时回读会员资料。
        String phone = order.buyerPhoneSnapshot() != null || buyer == null ? order.buyerPhoneSnapshot() : buyer.phone();
        return new OrderParty(buyer == null ? null : buyer.displayName(), mask(phone),
                club == null ? null : club.name(), address == null ? null : address.receiverName(),
                address == null ? null : mask(address.receiverPhone()), club == null ? null : club.levelName(),
                trade.buyerOrderCount(order.userNo()), null, address == null ? null : address.detailAddress(),
                address == null ? null : address.provinceCode(), address == null ? null : address.cityCode(),
                address == null ? null : address.districtCode());
    }

    private List<OrderItemView> lineViews(OrderHead order, List<OrderReadLine> lines, List<OrderDeliveryShipment> shipments,
                                          List<OrderDeliveryLine> deliveries, List<OrderAfterSaleRead> requests,
                                          String focusAfterSaleNo, Map<String, String> warehouseLabels,
                                          OrderDetailLabels display) {
        // 仅历史缺快照的行使用商品主档回查，新单缺失的可选资料不随主档更新而改变。
        var references = references(lines, row -> row.baseUnitSnapshot() == null ? row.skuCode() : null);
        var suppliers = resolveBatch(references.values(), OrderCatalogReference::supplierCode,
                supply::supplierLabels, OrderSupplierLabel::supplierCode);
        var shipmentsById = index(shipments, OrderDeliveryShipment::id);
        var deliveredByLine = new HashMap<OrderLineKey, List<OrderDeliveryLine>>();
        for (var delivery : deliveries) {
            var source = OrderLineKey.fromDelivery(delivery);
            if (source != null && delivery.shippedQty() > 0) {
                deliveredByLine.computeIfAbsent(source, ignored -> new ArrayList<>()).add(delivery);
            }
        }
        var afterSaleByLine = requests.stream().filter(request -> request.orderItemId() != null)
                .collect(Collectors.groupingBy(row -> new OrderLineKey(row.itemKind(), row.orderItemId())));
        return lines.stream().map(line -> {
            var ref = references.get(line);
            var supplier = ref == null ? null : suppliers.get(ref);
            boolean gift = "GIFT".equals(line.itemKind());
            var related = afterSaleByLine.getOrDefault(new OrderLineKey(line.itemKind(), line.id()), List.of());
            var chosen = selectAfterSale(related, focusAfterSaleNo);
            var warehouseNames = deliveredByLine.getOrDefault(new OrderLineKey(line.itemKind(), line.id()), List.of()).stream()
                    .map(delivery -> shipmentsById.get(delivery.shipmentId())).filter(Objects::nonNull)
                    .map(OrderDeliveryShipment::warehouseName).filter(Objects::nonNull).distinct().toList();
            if ((warehouseNames.isEmpty() || line.shippedQty() < line.quantity()) && line.defaultWarehouseCode() != null) {
                var assigned = warehouseLabels.getOrDefault(line.defaultWarehouseCode(), line.defaultWarehouseCode());
                warehouseNames = Stream.concat(warehouseNames.stream(), Stream.of(assigned)).distinct().toList();
            }
            var cover = line.coverFileKey() == null ? null : new OrderFileReference(
                    line.coverFileKey(), storage.publicImageUrl(line.coverFileKey()).orElse(null));
            // 旧单可参考当前分类，但今天的计量单位不能用于换算已成交的数量。
            String unit = line.baseUnitSnapshot();
            String baseUnit = unit == null ? null : display.label("product_unit", unit);
            String supplierName = supplier == null ? line.supplierNameSnapshot() : supplier.name();
            return new OrderItemView(cover, line.productName(), ref == null ? line.categoryNameSnapshot() : ref.categoryName(),
                    line.productCode() != null || ref == null ? line.productCode() : ref.productCode(),
                    line.skuCode() != null || ref == null ? line.skuCode() : ref.skuCode(),
                    line.skuSpec() != null || ref == null ? line.skuSpec() : ref.spec(), line.unitPrice(),
                    line.quantity(), baseUnit, gift ? null : discountBps(order),
                    line.lineDiscountAmount(), line.subtotal(), supplierName == null ? List.of() : List.of(supplierName), warehouseNames,
                    line.itemKind(), chosen == null ? null : afterSaleStatus(chosen), Long.toUnsignedString(line.id()),
                    lineStatus(order, line, related), chosen == null ? null : chosen.afterSaleNo(),
                    returnedQty(line, related), exchangedQty(line, related), saleSnapshot(line, baseUnit, display));
        }).toList();
    }

    // 上游只读售后商品行的最终核收数量，不连接逐次回执，不按同 SKU 或申请数量推算。
    static Integer returnedQty(OrderReadLine line, List<OrderAfterSaleRead> related) {
        if (!"SALE".equals(line.itemKind())) return null;
        long total = 0;
        for (var row : related) {
            if (!"RETURN_REFUND".equals(row.requestedType()) || !"SALE".equals(row.itemKind())
                    || !Objects.equals(row.orderItemId(), line.id())) continue;
            if (row.returnedQty() == null) {
                if ("COMPLETED".equals(row.status())) return null;
                continue;
            }
            if ("COMPLETED".equals(row.status()) || "INSPECTING".equals(row.status())) total += row.returnedQty();
        }
        return total > 0 && total <= line.quantity() ? (int) total : null;
    }

    static Integer exchangedQty(OrderReadLine line, List<OrderAfterSaleRead> related) {
        long total = 0;
        for (var row : related) {
            if (!"EXCHANGE".equals(row.requestedType()) || !Objects.equals(line.itemKind(), row.itemKind())
                    || !Objects.equals(line.id(), row.orderItemId())) continue;
            if (!"COMPLETED".equals(row.status()) && !"INSPECTING".equals(row.status())) continue;
            if (row.exchangedQty() == null && "INSPECTING".equals(row.status())) continue;
            if (row.exchangedQty() == null || row.exchangedQty() <= 0 || row.quantity() == null
                    || row.exchangedQty() > row.quantity()) return null;
            total += row.exchangedQty();
        }
        return total > 0 && total <= line.quantity() ? (int) total : null;
    }

    // 成交单位、数量及单价必须来自同一份快照。不能用当前 SKU 箱规倒推历史成交。
    private static OrderSaleSnapshot saleSnapshot(OrderReadLine line, String baseUnit, OrderDetailLabels display) {
        if (line.saleQuantity() == null || line.saleQuantity() <= 0
                || line.packQty() == null || line.packQty() <= 0 || (long) line.saleQuantity() * line.packQty() != line.quantity()
                || line.saleUnitPrice() == null || !("SINGLE".equals(line.saleUnit()) || "CASE".equals(line.saleUnit()))) {
            return null;
        }
        String name = "CASE".equals(line.saleUnit()) ? display.label("product_aux_unit", "箱") : baseUnit;
        return new OrderSaleSnapshot(line.saleUnit(), name, line.saleQuantity(), line.saleUnitPrice(), line.packQty());
    }

    private static OrderAfterSaleRead selectAfterSale(List<OrderAfterSaleRead> matches, String focus) {
        if (focus != null) {
            return matches.stream().filter(row -> row.afterSaleNo().equals(focus)).findFirst().orElse(null);
        }
        return matches.stream().map(OrderAfterSaleRead::afterSaleNo).distinct().limit(2).count() == 1 ? matches.getFirst() : null;
    }

    static OrderItemStatus lineStatus(OrderHead order, OrderReadLine line, List<OrderAfterSaleRead> requests) {
        if (order.displayStatus() == null) return null;
        if ("GIFT".equals(line.itemKind()) && requests.isEmpty()) {
            // 旧已完成订单未采集独立的赠品签收凭证，不能根据已发数补造实签或关联同 ID 的实购售后。
            if (order.displayStatus() == OrderFulfillmentStatus.COMPLETED && line.acceptedQty() < line.quantity()) return null;
            return lineStatus(line, List.of());
        }
        return lineStatus(line, requests);
    }

    static OrderItemStatus lineStatus(OrderReadLine item, List<OrderAfterSaleRead> requests) {
        if (requests.stream().anyMatch(row -> AFTER_SALE_PENDING.contains(row.status()))) {
            return OrderItemStatus.PENDING_AFTER_SALE;
        }
        if (requests.stream().anyMatch(row -> row.status().equals("COMPLETED"))) {
            return OrderItemStatus.AFTER_SALE_COMPLETED;
        }
        if (item.acceptedQty() >= item.quantity()) {
            return OrderItemStatus.SIGNED;
        }
        return item.shippedQty() > 0 ? OrderItemStatus.PENDING_SIGN : OrderItemStatus.PENDING_OUTBOUND;
    }

    private OrderPayment payment(String orderNo, String status, String financialStatus, Instant due, Instant paidAt,
                                 List<OrderAfterSale> requests, OrderRefundSummary summary, BigDecimal received) {
        var related = requests.stream().map(OrderAfterSale::afterSaleNo).collect(Collectors.toSet());
        var history = finance.refunds(orderNo).stream()
                .map(r -> new OrderPayment.Refund(r.refundNo(),
                        related.contains(r.afterSaleNo()) ? r.afterSaleNo() : null, r.amount(), r.currency(),
                        refundStatus(r.status()), "SUCCEEDED".equals(r.status()) ? utc(r.refundedAt()) : null))
                .toList();
        var latest = history.isEmpty() ? null : history.getFirst();
        var totals = refundTotals(summary, history, received);
        return new OrderPayment(status, financialStatus, due, paidAt,
                latest == null ? unresolvedRefund(orderNo, summary != null) : latest.status(),
                latest == null ? null : latest.refundNo(), history, totals.refunded(), totals.pending(), totals.net());
    }

    record RefundTotals(BigDecimal refunded, BigDecimal pending, BigDecimal net) {}

    // 仅从本单销售退款取数。无回执、原交易丢失或汇总与逐笔不一致时，不把未知金额显示为零。
    static RefundTotals refundTotals(OrderRefundSummary summary, List<OrderPayment.Refund> history, BigDecimal received) {
        var unknown = new RefundTotals(null, null, null);
        if (summary == null) {
            return history.isEmpty() ? new RefundTotals(BigDecimal.ZERO, BigDecimal.ZERO, received) : unknown;
        }
        if (summary.unmatched() || history.isEmpty()) return unknown;
        BigDecimal success = BigDecimal.ZERO;
        BigDecimal pending = BigDecimal.ZERO;
        boolean failed = false;
        for (var row : history) {
            if (!"CNY".equals(row.currency()) || row.amount() == null || row.amount().signum() <= 0) return unknown;
            if ("SUCCESS".equals(row.status())) success = success.add(row.amount());
            else if ("PROCESSING".equals(row.status())) pending = pending.add(row.amount());
            else if ("FAILED".equals(row.status())) failed = true;
            else return unknown;
        }
        if (success.compareTo(summary.refundedAmount()) != 0 || summary.pending() != (pending.signum() > 0)
                || summary.failed() != failed) return unknown;
        var net = received == null || received.compareTo(success) < 0 ? null : received.subtract(success);
        return new RefundTotals(success, pending, net);
    }

    // 财务有退款但无法核实原支付归属时，保留异常提示。仅可展示本单已落库的在途进度，
    // 不返回未核验的退款编号、金额或成功状态，也不将缺失凭据解释为无需退款。
    private String unresolvedRefund(String orderNo, boolean hasRefund) {
        if (!hasRefund) return "NOT_REQUIRED";
        var snapshot = refundProgress.find(orderNo);
        return snapshot != null && "PENDING".equals(snapshot.status()) && snapshot.refunding() != null
                && snapshot.refunding().signum() > 0 ? "PROCESSING" : null;
    }

    private static String refundStatus(String raw) {
        return switch (raw) {
            case "SUCCEEDED" -> "SUCCESS";
            case "INVALID_RECEIPT" -> null;
            case "FAILED" -> "FAILED";
            default -> "PROCESSING";
        };
    }

    private static List<OrderAfterSale> afterSaleViews(List<OrderAfterSaleRead> requests,
                                                       Map<OrderLineKey, OrderReadLine> items,
                                                       Map<String, List<String>> actions,
                                                       List<OrderAfterSaleReads.ShippingEvent> shipping) {
        var events = shipping.stream()
                .filter(e -> actions.getOrDefault(e.afterSaleNo(), List.of()).contains("DETAIL"))
                .filter(e -> "RETURN_SHIP".equals(e.eventType()) || (e.orderItemId() != null
                        && items.containsKey(new OrderLineKey(e.itemKind(), e.orderItemId()))))
                .collect(Collectors.groupingBy(OrderAfterSaleReads.ShippingEvent::afterSaleNo,
                        Collectors.mapping(ManageOrderQueries::shippingView, Collectors.toList())));
        return requests.stream().collect(Collectors.groupingBy(OrderAfterSaleRead::id,
                        java.util.LinkedHashMap::new, Collectors.toList())).values().stream().map(rows -> {
            var first = rows.getFirst();
            String type = first.requestedType().equals("EXCHANGE") ? "EXCHANGE" : "RETURN";
            String stage = switch (first.status()) {
                case "COMPLETED" -> "DONE";
                case "REJECTED" -> "REJECTED";
                case "CANCELLED" -> null;
                default -> "PENDING";
            };
            String names = rows.stream().filter(row -> row.orderItemId() != null)
                    .map(row -> items.get(new OrderLineKey(row.itemKind(), row.orderItemId()))).filter(Objects::nonNull).map(OrderReadLine::productName).distinct()
                    .collect(Collectors.joining("、"));
            return new OrderAfterSale(first.afterSaleNo(), names.isEmpty() ? null : names,
                    rows.stream().map(OrderAfterSaleRead::quantity).filter(Objects::nonNull).mapToInt(Integer::intValue).sum(),
                    type, afterSaleStatus(first), stage, "DONE".equals(stage) ? type : null, first.trackingNo(),
                    null, actions.getOrDefault(first.afterSaleNo(), List.of()),
                    first.status(), events.getOrDefault(first.afterSaleNo(), List.of()),
                    rows.stream().filter(row -> row.orderItemId() != null).map(row -> {
                        var line = items.get(new OrderLineKey(row.itemKind(), row.orderItemId()));
                        return new OrderAfterSale.Line(row.itemKind(), String.valueOf(row.orderItemId()),
                                line == null ? null : line.productName(), line == null ? null : line.skuCode(),
                                line == null ? null : line.skuSpec(), row.quantity(),
                                line == null ? null : returnedQty(line, List.of(row)),
                                line != null && actions.getOrDefault(row.afterSaleNo(), List.of()).contains("DETAIL")
                                        ? row.differenceReceivedQty() : null,
                                line == null ? null : exchangedQty(line, List.of(row)));
                    }).toList());
        }).toList();
    }

    private static OrderAfterSale.Shipping shippingView(OrderAfterSaleReads.ShippingEvent e) {
        boolean express = "EXPRESS".equals(e.mode());
        return new OrderAfterSale.Shipping(e.eventType(), e.itemKind(),
                e.orderItemId() == null ? null : Long.toUnsignedString(e.orderItemId()), e.mode(),
                express ? e.carrier() : null, express ? e.trackingNo() : null, utc(e.occurredAt()));
    }

    private static String afterSaleStatus(OrderAfterSaleRead row) {
        return switch (row.status()) {
            case "PENDING_REVIEW" -> "PENDING_REVIEW";
            case "COMPLETED" -> row.requestedType().equals("EXCHANGE") ? "EXCHANGED" : "RETURNED";
            case "REJECTED" -> "REJECTED";
            case "CANCELLED" -> "CANCELED";
            default -> "PROCESSING";
        };
    }

    private static OrderLogistics logistics(OrderHead order, OrderParty party, List<OrderReadLine> lines,
                                             List<OrderWarehouseTask> tasks,
                                             List<OrderDeliveryShipment> shipments, List<DeliveryReceipt> acceptances,
                                             List<String> defaults, List<DispatchWarehouse> locations, OrderDetailLabels display) {
        var byShipment = index(acceptances, DeliveryReceipt::shipmentNo);
        var warehouseNames = warehouses(tasks, defaults);
        boolean exceptional = acceptances.stream().anyMatch(DeliveryReceipt::discrepancy)
                || shipments.stream().anyMatch(shipment -> {
                    var receipt = byShipment.get(shipment.shipmentNo());
                    return receipt != null && receipt.needsCheck(shipment.status());
                });
        boolean whollySigned = !exceptional && !acceptances.isEmpty() && lines.stream().anyMatch(item -> item.itemKind().equals("SALE"))
                && lines.stream().allMatch(item -> item.acceptedQty() == item.quantity());
        var legs = shipments.stream().map(shipment -> {
            var accepted = byShipment.get(shipment.shipmentNo());
            var status = accepted == null ? shipment.status() : accepted.shipmentStatus(shipment.status());
            return new OrderLogisticsLeg("CUSTOMER_DELIVERY", shipment.warehouseName(), party.receiverName(),
                    status, display.label("trade_order_shipment_status", status), shipment.deliveryMode(),
                    shipment.carrierName(), shipment.trackingNo(),
                    utc(shipment.shippedAt()), null, accepted == null || accepted.needsCheck(shipment.status()) ? null : utc(accepted.acceptedAt()), shipment.shipmentNo(),
                    accepted == null ? null : accepted.acceptanceNo());
        }).toList();
        var taskNumbers = tasks.stream().map(OrderWarehouseTask::taskNo).distinct().toList();
        var routeNames = locations.stream().collect(Collectors.groupingBy(DispatchWarehouse::warehouseName));
        String route = warehouseNames.isEmpty() ? null : warehouseNames.stream()
                .map(name -> routeWarehouse(name, routeNames.getOrDefault(name, List.of()))).collect(Collectors.joining("、"))
                + (party.receiverName() == null ? "" : " → " + party.receiverName());
        // 已结束的订单没有回执时，不能用履约进度补造签收事实，也不能继续显示待签收。
        String signStatus = whollySigned ? "SIGNED" : "PART_SIGNED";
        if (exceptional && lines.stream().noneMatch(line -> line.acceptedQty() > 0)) {
            // 全批拒收或短少时，不能把零实签显示为部分签收。具体异常由配送批次展示。
            signStatus = null;
        }
        if (acceptances.isEmpty()) {
            signStatus = switch (order.workflowStatus()) {
                case CANCELLED, CLOSED, COMPLETED -> null;
                case null -> null;
                default -> "WAITING";
            };
        }
        return new OrderLogistics(route, null, signStatus,
                whollySigned ? utc(acceptances.getLast().acceptedAt()) : null,
                whollySigned && acceptances.size() == 1 ? acceptances.getFirst().acceptanceNo() : null, legs,
                taskNumbers.size() == 1 ? taskNumbers.getFirst() : null, warehouseNames, null, null);
    }

    private Map<Long, OrderDisplayName> eventStaff(List<OrderReadEvent> events, List<OrderPriceEvent> prices) {
        var staffIds = java.util.stream.Stream.concat(
                events.stream().filter(row -> "STAFF".equals(row.operatorType())).map(OrderReadEvent::operatorId),
                prices.stream().map(OrderPriceEvent::actorId)).filter(Objects::nonNull).distinct().toList();
        return staffIds.isEmpty() ? Map.of() : index(identity.staffNames(staffIds), OrderDisplayName::id);
    }

    private static String employeeName(Map<Long, OrderDisplayName> staff, Long id) {
        var employee = id == null ? null : staff.get(id);
        return employee == null ? null : employee.name();
    }

    private OrderDiscountInfo discountDetail(OrderHead order, OrderDiscountInfo permission, List<OrderPriceEvent> prices,
                                             Map<Long, OrderDisplayName> staff) {
        var original = permission.canRestore() ? administration.initialPrice(order.id()) : null;
        String reason = permission.canRestore() && original == null && !permission.eligible()
                ? "缺少可恢复的初始报价" : permission.reason();
        // 只用订单当前计价版本的快照，规则被修改或停用后也不会改写原确认信息。
        var current = prices.stream().filter(p -> Objects.equals(order.pricingVersion(), p.versionNo())
                && "SALES_ADJUST".equals(p.source())).findFirst().orElse(null);
        var history = prices.reversed().stream().limit(5).map(p -> new OrderDiscountChange(
                employeeName(staff, p.actorId()), p.source(), utc(p.createdAt()), rateBps(p.beforeRate()),
                rateBps(p.afterRate()), p.beforePayableAmount(), p.afterPayableAmount())).toList();
        Integer currentRate = discountBps(order);
        if (currentRate == null && order.discountAmount().signum() == 0) {
            currentRate = 10000;
        }
        return new OrderDiscountInfo(permission.eligible(), original != null, reason, permission.options(),
                original == null ? null : original.payableAmount(), currentRate,
                current == null ? null : current.ruleCode(), current == null ? null : current.ruleName(),
                current == null ? null : employeeName(staff, current.actorId()),
                current == null ? null : utc(current.createdAt()), history);
    }

    private List<OrderTimelineNode> timelineLogs(List<OrderReadEvent> events, OrderParty party,
                                                 Map<Long, OrderDisplayName> staff, OrderDetailLabels display) {
        return events.stream().map(event -> {
            var employee = event.operatorId() == null ? null : staff.get(event.operatorId());
            String name = switch (event.operatorType()) {
                case "STAFF" -> employee == null ? null : employee.name();
                case "CUSTOMER" -> party.buyerName();
                case "SYSTEM" -> "系统";
                default -> null;
            };
            return new OrderTimelineNode(display.status(event.toStatus()), "DONE", utc(event.occurredAt()), event.remark(), name);
        }).toList();
    }

    private static OrderStatusNodes workflow(OrderHead order, List<OrderReadEvent> events, List<OrderTimelineNode> logs,
                                             List<OrderAfterSale> requests,
                                             OrderInvoice invoice, OrderLogistics logistics, OrderDetailLabels display,
                                             Instant cashAt, Instant signedAt) {
        String currentCode = order.workflowStatus().name();
        String current = display.status(currentCode);
        var currentStep = new OrderTimelineNode(current, "CURRENT", null, null, null);
        var steps = new ArrayList<OrderTimelineNode>();
        steps.add(new OrderTimelineNode(display.event("PLACED"), "DONE", utc(order.createdAt()), null, null));
        // 状态日志按发生时间、主键升序读取。同一状态取最近一条记录补充当前节点。
        for (int i = 0; i < logs.size(); i++) {
            var log = logs.get(i);
            // 字典允许同名，只有业务编码可用于判定当前节点。
            if (currentCode.equals(OrderDetailLabels.workflowCode(events.get(i).toStatus()))) {
                currentStep = new OrderTimelineNode(current, "CURRENT", log.occurredAt(), log.summary(), log.actorName());
            } else {
                steps.add(log);
            }
        }
        if (cashAt != null) {
            steps.add(new OrderTimelineNode(display.event("CASH_RECEIVED"), "DONE", cashAt, null, null));
        }
        if (signedAt != null) {
            steps.add(new OrderTimelineNode(display.event("CONTRACT_SIGNED"), "DONE", signedAt, null, null));
        }
        if (logistics.signedAt() != null) {
            steps.add(new OrderTimelineNode(display.event("RECEIVED"), "DONE", logistics.signedAt(), null, null));
        }
        steps.sort(Comparator.comparing(OrderTimelineNode::occurredAt, Comparator.nullsLast(Comparator.naturalOrder())));
        steps.add(currentStep);
        var services = new ArrayList<OrderTimelineNode>();
        // 线下开票的票面日期可以留空，不能用申请时间代替，也不能据此倒推开票状态。
        if (invoice.status() == InvoiceStatus.ISSUED) {
            services.add(new OrderTimelineNode(display.label("finance_invoice_status", "ISSUED"),
                    "DONE", invoice.issuedAt(), null, null));
        } else if (invoice.status() == InvoiceStatus.PENDING) {
            services.add(new OrderTimelineNode(display.event("INVOICE_REQUESTED"), "DONE", invoice.appliedAt(), null, null));
        }
        for (var request : requests) {
            services.add(new OrderTimelineNode("售后 " + request.afterSaleNo(),
                    "PENDING".equals(request.stage()) ? "CURRENT" : "DONE", null, request.goods(), null));
        }
        return new OrderStatusNodes(current, List.copyOf(steps), List.copyOf(services));
    }

    private List<DispatchWarehouse> dispatchWarehouses(List<String> codes) {
        return codes.isEmpty() ? List.of() : supply.warehouseLabels(codes.stream().distinct().toList());
    }

    private static Map<String, String> warehouseLabels(List<DispatchWarehouse> locations) {
        return locations.stream().collect(Collectors.toMap(DispatchWarehouse::warehouseCode, DispatchWarehouse::warehouseName));
    }

    private static String routeWarehouse(String name, List<DispatchWarehouse> matches) {
        // 历史任务可能只有仓名，缺少唯一的仓库资料时不推测仓别。
        if (matches.size() != 1) {
            return name;
        }
        String type = matches.getFirst().headquarters() ? "总部仓" : "城市仓";
        return name.contains(type) ? name : name + "（" + type + "）";
    }

    private static List<String> warehouses(List<OrderWarehouseTask> tasks, List<String> defaults) {
        return Stream.concat(tasks.stream().map(OrderWarehouseTask::warehouseName), defaults.stream())
                .filter(Objects::nonNull).map(String::strip).filter(name -> !name.isEmpty()).distinct().toList();
    }

    private static BigDecimal remaining(OrderHead order, OrderCollectionsRead receivable, BigDecimal received) {
        if (receivable != null) {
            return receivable.receivableAmount().subtract(receivable.adjustedAmount())
                    .subtract(receivable.receivedAmount()).max(BigDecimal.ZERO);
        }
        return order.settlementMode() == OrderSettlementMode.CASH && received != null
                ? order.payableAmount().subtract(received).max(BigDecimal.ZERO) : null;
    }

    private static OrderInvoice invoiceView(OrderInvoiceRead facts, InvoiceEligibility.Decision decision, boolean reversed) {
        if (facts != null) {
            return new OrderInvoice(facts.status(), "MERCHANT_ORDER", facts.invoiceType(), facts.documentType(), utc(facts.appliedAt()),
                    utc(facts.issuedAt()), null, null, null, facts.requestNo(), facts.hasFile(), false, false);
        }
        if (reversed) {
            boolean zero = decision.error() == com.rigour.mall.finance.api.FinanceError.INVOICE_BLOCK_FULL_REFUND
                    || decision.error() == com.rigour.mall.finance.api.FinanceError.INVOICE_BLOCK_CREDIT_ADJUSTED;
            return new OrderInvoice(InvoiceStatus.ISSUED, "MERCHANT_ORDER", null, null, null, null,
                    null, null, null, null, false, true, zero);
        }
        // 申请条件只解释为什么不能申请，不产生额外的发票状态。
        return new OrderInvoice(InvoiceStatus.NOT_APPLIED, null, null, null, null, null, null, null, decision.reason(), null, false, false, false);
    }

    private static Integer discountBps(OrderHead order) {
        return rateBps(order.discountRate());
    }

    private static Integer rateBps(BigDecimal rate) {
        return rate == null || rate.signum() < 0 || rate.compareTo(BigDecimal.ONE) > 0
                ? null : rate.movePointRight(4).intValue();
    }

    private static Instant utc(LocalDateTime time) {
        return time == null ? null : time.toInstant(ZoneOffset.UTC);
    }

    private static String enumName(Enum<?> value) {
        return value == null ? null : value.name();
    }

    private static String mask(String phone) {
        if (phone == null || phone.isBlank()) {
            return null;
        }
        return phone.matches("[0-9]{11}") ? phone.substring(0, 3) + "****" + phone.substring(7) : "****";
    }

    private Map<OrderHead, OrderBuyerIdentity> buyers(List<OrderHead> orders) {
        return resolveBatch(orders, OrderHead::userNo, identity::buyers, OrderBuyerIdentity::userNo);
    }

    private Map<OrderHead, OrderClubIdentity> clubs(List<OrderHead> orders) {
        return resolveBatch(orders, OrderHead::clubCode, customer::clubs, OrderClubIdentity::clubCode);
    }

    private <T> Map<T, OrderCatalogReference> references(Collection<T> items, Function<T, String> skuCode) {
        return resolveBatch(items, skuCode, catalog::references, OrderCatalogReference::skuCode);
    }

    // 每个领域按当前页去重后的业务编号批查一次，缺失的主档不参与归并。
    private static <T, R> Map<T, R> resolveBatch(Collection<T> sources, Function<T, String> code,
            Function<List<String>, List<R>> load, Function<R, String> resultCode) {
        var codes = sources.stream().map(code).filter(Objects::nonNull).distinct().toList();
        if (codes.isEmpty()) {
            return Map.of();
        }
        var byCode = index(load.apply(codes), resultCode);
        var matched = new HashMap<T, R>();
        for (var source : sources) {
            var value = byCode.get(code.apply(source));
            if (value != null) {
                matched.put(source, value);
            }
        }
        return matched;
    }

    private static <K, T> Map<K, T> index(List<T> rows, Function<T, K> key) {
        return rows.stream().collect(Collectors.toMap(key, Function.identity()));
    }

    private static void authorize(Actor actor) {
        // 菜单定义为 GLOBAL。未获全局订单读取授权时，列表、详情和所有关联事实均不可访问。
        if (actor.access().permissions().get(ORDERS) != Scope.ALL) {
            throw TradeError.ORDER_LIST_FORBIDDEN.exception();
        }
    }
}
