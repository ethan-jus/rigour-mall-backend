package com.rigour.mall.usecase.trade;

import com.rigour.mall.aftersale.api.OrderAfterSaleRead;
import com.rigour.mall.aftersale.api.OrderAfterSaleReads;
import com.rigour.mall.catalog.api.OrderCatalogReads;
import com.rigour.mall.catalog.api.OrderCatalogReference;
import com.rigour.mall.catalog.api.cash.CashOrderRule;
import com.rigour.mall.contract.api.OrderAgreementFact;
import com.rigour.mall.contract.api.OrderContractReads;
import com.rigour.mall.customer.api.OrderClubIdentity;
import com.rigour.mall.customer.api.OrderClubReads;
import com.rigour.mall.finance.api.OrderCollectionsRead;
import com.rigour.mall.finance.api.OrderFinanceReads;
import com.rigour.mall.finance.api.OrderInvoiceRead;
import com.rigour.mall.finance.api.OrderReceivableFact;
import com.rigour.mall.foundation.BizException;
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
import com.rigour.mall.supply.api.OrderWarehouseTask;
import com.rigour.mall.trade.api.OrderAcceptance;
import com.rigour.mall.trade.api.OrderCollectionGroup;
import com.rigour.mall.trade.api.OrderDisplayStatus;
import com.rigour.mall.trade.api.OrderFulfillmentStatus;
import com.rigour.mall.trade.api.OrderGoodsSummary;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderPaymentStage;
import com.rigour.mall.trade.api.OrderPriceEvent;
import com.rigour.mall.trade.api.OrderReadEvent;
import com.rigour.mall.trade.api.OrderReadFilters;
import com.rigour.mall.trade.api.OrderReadLine;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.usecase.trade.view.OrderAfterSale;
import com.rigour.mall.usecase.trade.view.OrderAmounts;
import com.rigour.mall.usecase.trade.view.OrderDetail;
import com.rigour.mall.usecase.trade.view.OrderDiscountChange;
import com.rigour.mall.usecase.trade.view.OrderDiscountInfo;
import com.rigour.mall.usecase.trade.view.OrderFileReference;
import com.rigour.mall.usecase.trade.view.OrderGoods;
import com.rigour.mall.usecase.trade.view.OrderInvoice;
import com.rigour.mall.usecase.trade.view.OrderItemView;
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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 根据各领域只读接口组装运营后台订单列表和详情。 */
@Service
public class ManageOrderQueries {
    /** IAM 中订单列表页面采用全局授权。 */
    public static final String ORDERS = "orders";
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");
    private static final Pattern ORDER_NUMBER = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,31}");

    private static final Set<String> AFTER_SALE_PENDING = Set.of("PENDING_REVIEW", "APPROVED", "RETURNING", "INSPECTING");

    private final TradeOrderReads trade;
    private final OrderIdentityReads identity;
    private final OrderClubReads customer;
    private final OrderCatalogReads catalog;
    private final OrderSupplyReads supply;
    private final OrderFinanceReads finance;
    private final OrderAfterSaleReads afterSale;
    private final OrderContractReads contract;
    private final CosObjectStorage storage;
    private final OrderContractFiles files;
    private final OrderOperatingPolicy operations;
    private final TradeOrderAdministration administration;

    ManageOrderQueries(TradeOrderReads trade, OrderIdentityReads identity, OrderClubReads customer,
                       OrderCatalogReads catalog, OrderSupplyReads supply, OrderFinanceReads finance,
                       OrderAfterSaleReads afterSale, OrderContractReads contract, CosObjectStorage storage,
                       OrderOperatingPolicy operations, TradeOrderAdministration administration, OrderContractFiles files) {
        this.trade = trade;
        this.identity = identity;
        this.customer = customer;
        this.catalog = catalog;
        this.supply = supply;
        this.finance = finance;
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
        long offset = (long) (request.page() - 1) * request.size();
        var filters = filters(request);
        if (request.paymentStatus() != null || request.collectionGroup() != null) {
            return selectWithFinancialFilters(actor, request, filters, offset);
        }
        var totals = trade.stats(filters);
        var stats = new OrderListStats(totals.orderCount(), totals.totalPayableAmount(),
                totals.pendingPaymentOrderCount(), totals.paidOrderCount(), totals.waitingCashOrderCount(),
                totals.waitingCreditOrderCount(), totals.releasedCashOrderCount(), totals.releasedCreditOrderCount());
        var heads = trade.page(filters, offset, request.size());
        return new OrderListPage(stats, heads.isEmpty() ? List.of() : rows(actor, heads),
                totals.orderCount(), request.page(), request.size());
    }

    OrderReadFilters filters(OrderListCriteria request) {
        if (request.keyword() != null && request.keyword().length() > 100) {
            throw BizException.badRequest("订单查询关键字不可超过 100 个字符");
        }
        String keyword = request.keyword() == null || request.keyword().isBlank() ? null : request.keyword().strip();
        List<String> buyers = keyword == null ? List.of() : identity.matchBuyerKeys(keyword);
        List<String> clubs = keyword == null ? List.of() : customer.matchClubKeys(keyword);
        return new OrderReadFilters(keyword,
                buyers, clubs,
                request.settlementMode(), request.displayStatus(), request.paymentStage(),
                request.orderDate() == null ? null : LocalDateTime.ofInstant(
                        request.orderDate().atStartOfDay(BUSINESS_ZONE).toInstant(), ZoneOffset.UTC),
                request.orderDate() == null ? null : LocalDateTime.ofInstant(
                        request.orderDate().plusDays(1).atStartOfDay(BUSINESS_ZONE).toInstant(), ZoneOffset.UTC));
    }

    /** 独立短事务读取一批导出候选，按商品原始游标推进。 */
    @Transactional(readOnly = true)
    public OrderExportBatch exportBatch(Actor actor, OrderListCriteria request, OrderReadFilters filters,
                                       LocalDateTime before, long beforeId) {
        AdminOrderPermissions.require(actor, AdminOrderPermissions.EXPORT);
        var batch = trade.scan(filters, before, beforeId, 100);
        if (batch.isEmpty()) {
            return new OrderExportBatch(List.of(), before, beforeId, false);
        }
        var visible = financialMatches(request, batch);
        return new OrderExportBatch(visible.isEmpty() ? List.of() : rows(actor, visible),
                batch.getLast().createdAt(), batch.getLast().id(), batch.size() == 100);
    }

    private OrderListPage selectWithFinancialFilters(Actor actor, OrderListCriteria request, OrderReadFilters filters, long offset) {
        // 所属模块只看这批已过滤订单。精确总数对候选用稳定游标遍历，不在应用构造全库编号集合。
        var selected = new ArrayList<OrderHead>(request.size());
        long total = 0;
        long waitingCash = 0;
        long waitingCredit = 0;
        long releasedCash = 0;
        long releasedCredit = 0;
        BigDecimal payable = BigDecimal.ZERO;
        LocalDateTime before = null;
        long beforeId = 0;
        List<OrderHead> batch;
        do {
            batch = trade.scan(filters, before, beforeId, 100);
            if (batch.isEmpty()) {
                break;
            }
            for (var order : financialMatches(request, batch)) {
                boolean isCredit = order.settlementMode() == OrderSettlementMode.CREDIT;
                if (total >= offset && selected.size() < request.size()) {
                    selected.add(order);
                }
                total++;
                payable = payable.add(order.payableAmount());
                if (order.paymentStage() == OrderPaymentStage.WAITING) {
                    waitingCredit += isCredit ? 1 : 0;
                    waitingCash += isCredit ? 0 : 1;
                } else if (order.paymentStage() == OrderPaymentStage.RELEASED) {
                    releasedCredit += isCredit ? 1 : 0;
                    releasedCash += isCredit ? 0 : 1;
                }
            }
            before = batch.getLast().createdAt();
            beforeId = batch.getLast().id();
        } while (batch.size() == 100);
        return new OrderListPage(new OrderListStats(total, payable, waitingCash + waitingCredit, releasedCash + releasedCredit,
                waitingCash, waitingCredit, releasedCash, releasedCredit),
                selected.isEmpty() ? List.of() : rows(actor, selected), total, request.page(), request.size());
    }

    private List<OrderHead> financialMatches(OrderListCriteria request, List<OrderHead> batch) {
        if (request.paymentStatus() == null && request.collectionGroup() == null) {
            return batch;
        }
        var numbers = batch.stream().collect(Collectors.toMap(OrderHead::id, OrderHead::orderNo));
        var settled = Set.copyOf(finance.settledOrdersOnPage(numbers));
        var paidCash = Set.copyOf(finance.cashPaidOrdersOnPage(numbers));
        var outstanding = request.collectionGroup() == OrderCollectionGroup.OUTSTANDING
                ? Set.copyOf(finance.outstandingOrdersOnPage(numbers)) : Set.<Long>of();
        return batch.stream().filter(order -> {
            boolean isCredit = order.settlementMode() == OrderSettlementMode.CREDIT;
            boolean paid = (isCredit ? settled : paidCash).contains(order.id());
            return (request.paymentStatus() == null || request.paymentStatus().name().equals(paymentStatus(order, paid)))
                    && (request.collectionGroup() == null || isCredit && (request.collectionGroup() == OrderCollectionGroup.SETTLED
                    ? settled : outstanding).contains(order.id()));
        }).toList();
    }

    private List<OrderListRow> rows(Actor actor, List<OrderHead> orders) {
        var ids = orders.stream().map(OrderHead::id).toList();
        var buyers = buyers(orders);
        var clubs = clubs(orders);
        var goods = index(trade.goods(ids), OrderGoodsSummary::orderId);
        var references = references(goods.values(), OrderGoodsSummary::skuCode);
        var numbers = orders.stream().collect(Collectors.toMap(OrderHead::id, OrderHead::orderNo));
        var invoices = index(finance.invoices(numbers), OrderInvoiceRead::orderId);
        var pendingAfterSales = Set.copyOf(afterSale.pendingOrders(numbers));
        var paidCredit = Set.copyOf(finance.settledOrdersOnPage(numbers));
        var paidCash = Set.copyOf(finance.cashPaidOrdersOnPage(numbers));
        var tasks = supply.tasks(numbers).stream().collect(Collectors.groupingBy(OrderWarehouseTask::orderId));
        var creditOrders = orders.stream().filter(row -> row.settlementMode() == OrderSettlementMode.CREDIT)
                .collect(Collectors.toMap(OrderHead::id, OrderHead::orderNo));
        var receivables = creditOrders.isEmpty() ? Map.<Long, OrderReceivableFact>of()
                : index(finance.receivablesOnPage(creditOrders), OrderReceivableFact::orderId);
        var agreements = creditOrders.isEmpty() ? Map.<Long, OrderAgreementFact>of()
                : index(contract.agreementsOnPage(creditOrders), OrderAgreementFact::orderId);
        var candidates = orders.stream().filter(row -> row.settlementMode() == OrderSettlementMode.CASH && row.paidAt() == null)
                .collect(Collectors.toMap(OrderHead::id, OrderHead::orderNo));
        var blocked = operations.blocked(actor, candidates);
        Instant now = Instant.now();
        var rules = candidates.isEmpty() ? List.<CashOrderRule>of()
                : operations.activeRules(actor, now, false);
        return orders.stream().map(row -> {
            var first = goods.get(row.id());
            var buyer = buyers.get(row);
            var club = clubs.get(row);
            var category = first == null ? null : references.get(first);
            String status = row.displayStatus().name();
            boolean related = blocked.contains(row.id());
            var discount = operations.discount(actor, row, related, rules, now);
            var receivable = receivables.get(row.id());
            var agreement = agreements.get(row.id());
            var dueDate = receivable != null && receivable.dueDate() != null ? receivable.dueDate()
                    : agreement == null || "VOID".equals(agreement.status()) ? null : agreement.dueDate();
            return new OrderListRow(row.orderNo(), utc(row.createdAt()), club == null ? null : club.name(),
                    buyer == null ? null : buyer.displayName(),
                    first == null ? new OrderGoods(null, 0, null, 0)
                            : new OrderGoods(first.productName(), first.quantity(),
                                    category == null ? null : category.categoryName(), first.lineCount()),
                    row.goodsAmount(), row.settlementMode().name(), discountBps(row), discountSource(row),
                    row.payableAmount(), warehouses(tasks.getOrDefault(row.id(), List.of())), status,
                    invoiceStatus(row, invoices.get(row.id()), pendingAfterSales.contains(row.id())),
                    operations.actions(actor, row, related, discount), row.version(), fulfillmentStatus(row.displayStatus()),
                    utc(row.closedAt()),
                    paymentStatus(row, (row.settlementMode() == OrderSettlementMode.CREDIT ? paidCredit : paidCash).contains(row.id())),
                    enumName(row.paymentStage()), row.termCode(), row.creditDays(), dueDate);
        }).toList();
    }

    /** 读取一笔可见订单及其真实履约、款项和服务记录。 */
    @Transactional(readOnly = true)
    public OrderDetail detail(Actor actor, String orderNo, String focusAfterSaleNo) {
        authorize(actor);
        if (orderNo == null || !ORDER_NUMBER.matcher(orderNo).matches()
                || (focusAfterSaleNo != null && !ORDER_NUMBER.matcher(focusAfterSaleNo).matches())) {
            throw BizException.badRequest("订单号或售后单号格式无效");
        }
        var order = trade.find(orderNo);
        if (order == null) {
            throw BizException.notFound("订单不存在");
        }
        long id = order.id();
        var orderKey = Map.of(id, order.orderNo());
        var relatedAfterSales = afterSale.byOrder(order.orderNo());
        if (focusAfterSaleNo != null && relatedAfterSales.stream()
                .noneMatch(record -> record.afterSaleNo().equals(focusAfterSaleNo))) {
            throw BizException.notFound("该订单没有这个售后单");
        }

        var party = party(order);
        var lines = trade.lines(id);
        var itemsById = index(lines.stream().filter(line -> line.itemKind().equals("SALE")).toList(), OrderReadLine::id);
        var requests = afterSaleViews(relatedAfterSales, itemsById);
        var pendingAfterSale = relatedAfterSales.stream().anyMatch(record -> AFTER_SALE_PENDING.contains(record.status()));
        var tasks = supply.tasks(orderKey);
        var shipments = supply.shipments(order.orderNo());
        var shipmentLines = supply.shipmentLines(order.orderNo());
        var logistics = logistics(party, lines, tasks, shipments, trade.acceptances(id));
        var items = lineViews(order, lines, shipments, shipmentLines, relatedAfterSales, focusAfterSaleNo);
        var receipts = finance.collections(order.orderNo());
        var cash = order.settlementMode() == OrderSettlementMode.CASH ? finance.cashPayment(order.orderNo()) : null;
        var refunds = finance.latestRefund(order.orderNo());
        var invoice = finance.invoices(orderKey).stream().findFirst().orElse(null);
        var agreement = order.settlementMode() == OrderSettlementMode.CREDIT ? contract.agreement(order.orderNo()) : null;
        String paymentStatus = paymentStatus(order, order.settlementMode() == OrderSettlementMode.CREDIT
                ? finance.settledOrdersOnPage(orderKey).contains(id) : cash != null);

        BigDecimal received = receipts == null ? (cash == null ? null : cash.paidAmount()) : receipts.receivedAmount();
        BigDecimal outstanding = remaining(order, receipts, received);
        Instant due = receipts != null && receipts.dueDate() != null
                ? receipts.dueDate().atStartOfDay(BUSINESS_ZONE).toInstant()
                : agreement != null && agreement.dueDate() != null
                        ? agreement.dueDate().atStartOfDay(BUSINESS_ZONE).toInstant() : utc(order.payExpireAt());
        var payment = new OrderPayment(paymentStatus,
                received != null && received.signum() > 0 ? "CONFIRMED" : "NOT_CONFIRMED", due,
                refunds == null ? "NOT_REQUIRED" : switch (refunds.status()) {
                    case "SUCCEEDED" -> "SUCCESS";
                    case "FAILED" -> "FAILED";
                    default -> "PROCESSING";
                }, refunds == null ? null : refunds.refundNo());

        String invoiceStatus = invoiceStatus(order, invoice, pendingAfterSale);
        var invoiceView = new OrderInvoice(invoiceStatus, invoice == null ? null : utc(invoice.appliedAt()),
                invoice == null ? null : utc(invoice.issuedAt()), null, null,
                !invoiceStatus.equals("BLOCKED") ? null : pendingAfterSale ? "该订单有尚未处理完的售后" : "订单尚未完成");
        String status = order.displayStatus().name();
        boolean related = operations.blocked(actor, orderKey).contains(id);
        Instant now = Instant.now();
        var discount = operations.discount(actor, order, related, operations.activeRules(actor, now, false), now);
        var events = trade.events(id);
        // 无销售调价授权的查看者不读取内部调整原因、确认人和规则快照。
        var prices = AdminOrderPermissions.allowed(actor, AdminOrderPermissions.ADJUST)
                ? administration.priceEvents(id) : List.<OrderPriceEvent>of();
        var staff = eventStaff(events, prices);
        discount = discountDetail(order, discount, prices, staff);
        var receivable = finance.receivablesOnPage(orderKey).stream().findFirst().orElse(null);
        var receivableView = receivable == null ? null : new OrderReceivableView(receivable.receivableNo(), receivable.status(),
                receivable.receivableAmount(), receivable.receivedAmount(),
                receivable.receivableAmount().subtract(receivable.adjustedAmount()).subtract(receivable.receivedAmount()).max(BigDecimal.ZERO),
                receivable.dueDate() == null ? null : receivable.dueDate().atStartOfDay(BUSINESS_ZONE).toInstant());
        var summary = new OrderOverview(order.orderNo(), utc(order.createdAt()), null, "普通销售订单", status,
                order.settlementMode().name(), operations.actions(actor, order, related, discount), order.version(),
                fulfillmentStatus(order.displayStatus()),
                utc(order.closedAt()),
                paymentStatus, enumName(order.paymentStage()));
        var logs = timelineLogs(events, party, staff);
        var nodes = workflow(order, logs, requests, invoiceView, logistics,
                cash == null ? null : utc(cash.paidAt()), agreement == null ? null : utc(agreement.signedAt()));
        var allLogs = new ArrayList<>(logs);
        for (var event : prices) {
            allLogs.add(new OrderTimelineNode("SALES_RESTORE".equals(event.source()) ? "恢复原订单折扣" : "设置销售折扣",
                    "DONE", utc(event.createdAt()), event.reason(), employeeName(staff, event.actorId())));
        }
        allLogs.sort(Comparator.comparing(OrderTimelineNode::occurredAt, Comparator.nullsLast(Comparator.naturalOrder())));
        return new OrderDetail(summary, discount,
                nodes, party, items, new OrderAmounts(order.goodsAmount(), order.discountAmount(), order.freightAmount(),
                        received, order.payableAmount(), outstanding), logistics, payment, invoiceView, requests,
                List.copyOf(allLogs), List.of(), agreement == null ? null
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
                                          String focusAfterSaleNo) {
        var references = references(lines, OrderReadLine::skuCode);
        var suppliers = resolveBatch(references.values(), OrderCatalogReference::supplierCode,
                supply::supplierLabels, OrderSupplierLabel::supplierCode);
        var shipmentsById = index(shipments, OrderDeliveryShipment::id);
        var deliveredByLine = deliveries.stream().collect(Collectors.groupingBy(OrderDeliveryLine::orderItemId));
        var afterSaleByLine = requests.stream().filter(request -> request.orderItemId() != null)
                .collect(Collectors.groupingBy(OrderAfterSaleRead::orderItemId));
        return lines.stream().map(line -> {
            var ref = references.get(line);
            var supplier = ref == null ? null : suppliers.get(ref);
            var related = line.itemKind().equals("GIFT") ? List.<OrderAfterSaleRead>of()
                    : afterSaleByLine.getOrDefault(line.id(), List.of());
            var chosen = selectAfterSale(related, focusAfterSaleNo);
            var warehouseNames = deliveredByLine.getOrDefault(line.id(), List.of()).stream()
                    .filter(delivery -> delivery.gift() == line.itemKind().equals("GIFT"))
                    .map(delivery -> shipmentsById.get(delivery.shipmentId())).filter(Objects::nonNull)
                    .map(OrderDeliveryShipment::warehouseName).filter(Objects::nonNull).distinct().toList();
            var cover = line.coverFileKey() == null ? null : new OrderFileReference(
                    line.coverFileKey(), storage.publicImageUrl(line.coverFileKey()).orElse(null));
            return new OrderItemView(cover, line.productName(), ref == null ? null : ref.categoryName(),
                    line.productCode() != null || ref == null ? line.productCode() : ref.productCode(),
                    line.skuCode() != null || ref == null ? line.skuCode() : ref.skuCode(),
                    line.skuSpec() != null || ref == null ? line.skuSpec() : ref.spec(), line.unitPrice(),
                    line.quantity(), ref == null ? null : ref.baseUnit(), line.itemKind().equals("GIFT") ? null : discountBps(order),
                    line.lineDiscountAmount(), line.subtotal(), supplier == null ? List.of() : List.of(supplier.name()), warehouseNames,
                    line.itemKind(), chosen == null ? null : afterSaleStatus(chosen), Long.toUnsignedString(line.id()),
                    lineStatus(line, related), chosen == null ? null : chosen.afterSaleNo());
        }).toList();
    }

    private static OrderAfterSaleRead selectAfterSale(List<OrderAfterSaleRead> matches, String focus) {
        if (focus != null) {
            return matches.stream().filter(row -> row.afterSaleNo().equals(focus)).findFirst().orElse(null);
        }
        return matches.stream().map(OrderAfterSaleRead::afterSaleNo).distinct().limit(2).count() == 1 ? matches.getFirst() : null;
    }

    private static String lineStatus(OrderReadLine item, List<OrderAfterSaleRead> requests) {
        if (requests.stream().anyMatch(row -> AFTER_SALE_PENDING.contains(row.status()))) {
            return "PENDING_AFTER_SALE";
        }
        if (requests.stream().anyMatch(row -> row.status().equals("COMPLETED"))) {
            return "AFTER_SALE_COMPLETED";
        }
        if (item.acceptedQty() >= item.quantity()) {
            return "SIGNED";
        }
        return item.shippedQty() > 0 ? "PENDING_SIGN" : "PENDING_OUTBOUND";
    }

    private static List<OrderAfterSale> afterSaleViews(List<OrderAfterSaleRead> requests, Map<Long, OrderReadLine> items) {
        return requests.stream().collect(Collectors.groupingBy(OrderAfterSaleRead::id,
                        java.util.LinkedHashMap::new, Collectors.toList())).values().stream().map(rows -> {
            var first = rows.getFirst();
            String type = first.requestedType().equals("EXCHANGE") ? "EXCHANGE" : "RETURN";
            String stage = switch (first.status()) {
                case "COMPLETED" -> "DONE";
                case "REJECTED", "CANCELLED" -> "REJECTED";
                default -> "PENDING";
            };
            String names = rows.stream().map(OrderAfterSaleRead::orderItemId).filter(Objects::nonNull)
                    .map(items::get).filter(Objects::nonNull).map(OrderReadLine::productName).distinct()
                    .collect(Collectors.joining("、"));
            return new OrderAfterSale(first.afterSaleNo(), names.isEmpty() ? null : names,
                    rows.stream().map(OrderAfterSaleRead::quantity).filter(Objects::nonNull).mapToInt(Integer::intValue).sum(),
                    type, afterSaleStatus(first), stage, stage.equals("DONE") ? type : null, first.trackingNo(),
                    null, List.of());
        }).toList();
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

    private static OrderLogistics logistics(OrderParty party, List<OrderReadLine> lines, List<OrderWarehouseTask> tasks,
                                             List<OrderDeliveryShipment> shipments, List<OrderAcceptance> acceptances) {
        var byShipment = index(acceptances, OrderAcceptance::shipmentNo);
        var warehouseNames = warehouses(tasks);
        boolean whollySigned = !acceptances.isEmpty() && lines.stream().anyMatch(item -> item.itemKind().equals("SALE"))
                && lines.stream().filter(item -> item.itemKind().equals("SALE"))
                .allMatch(item -> item.acceptedQty() >= item.quantity());
        var legs = shipments.stream().map(shipment -> {
            var accepted = byShipment.get(shipment.shipmentNo());
            return new OrderLogisticsLeg("CUSTOMER_DELIVERY", shipment.warehouseName(), party.receiverName(),
                    deliveryStatus(shipment.status()), shipment.deliveryMode(), shipment.carrierName(), shipment.trackingNo(),
                    utc(shipment.shippedAt()), null, accepted == null ? null : utc(accepted.acceptedAt()), shipment.shipmentNo());
        }).toList();
        var taskNumbers = tasks.stream().map(OrderWarehouseTask::taskNo).distinct().toList();
        String route = warehouseNames.isEmpty() ? null : String.join("、", warehouseNames)
                + (party.receiverName() == null ? "" : " → " + party.receiverName());
        return new OrderLogistics(route, null, whollySigned ? "SIGNED" : acceptances.isEmpty() ? "WAITING" : "PART_SIGNED",
                whollySigned ? utc(acceptances.getLast().acceptedAt()) : null, null, legs,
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
                                                 Map<Long, OrderDisplayName> staff) {
        return events.stream().map(event -> {
            var employee = event.operatorId() == null ? null : staff.get(event.operatorId());
            String name = switch (event.operatorType()) {
                case "STAFF" -> employee == null ? null : employee.name();
                case "CUSTOMER" -> party.buyerName();
                case "SYSTEM" -> "系统";
                default -> null;
            };
            String eventStatus = event.toStatus().equals("PENDING_SIGN") ? "PENDING_AUTHORIZATION" : event.toStatus();
            return new OrderTimelineNode(statusLabel(eventStatus), "DONE", utc(event.occurredAt()), event.remark(), name);
        }).toList();
    }

    private static OrderStatusNodes workflow(OrderHead order, List<OrderTimelineNode> logs, List<OrderAfterSale> requests,
                                             OrderInvoice invoice, OrderLogistics logistics, Instant cashAt, Instant signedAt) {
        String current = statusLabel(order.displayStatus().name());
        var currentStep = new OrderTimelineNode(current, "CURRENT", null, null, null);
        var steps = new ArrayList<OrderTimelineNode>();
        steps.add(new OrderTimelineNode("已下单", "DONE", utc(order.createdAt()), null, null));
        // 状态日志按发生时间、主键升序读取。同一状态取最近一条记录补充当前节点。
        for (var log : logs) {
            if (current.equals(log.title())) {
                currentStep = new OrderTimelineNode(current, "CURRENT", log.occurredAt(), log.summary(), log.actorName());
            } else {
                steps.add(log);
            }
        }
        if (cashAt != null) {
            steps.add(new OrderTimelineNode("现金已到账", "DONE", cashAt, null, null));
        }
        if (signedAt != null) {
            steps.add(new OrderTimelineNode("合同已签署", "DONE", signedAt, null, null));
        }
        if (logistics.signedAt() != null) {
            steps.add(new OrderTimelineNode("客户已签收", "DONE", logistics.signedAt(), null, null));
        }
        steps.sort(Comparator.comparing(OrderTimelineNode::occurredAt, Comparator.nullsLast(Comparator.naturalOrder())));
        steps.add(currentStep);
        var services = new ArrayList<OrderTimelineNode>();
        if (invoice.issuedAt() != null || invoice.appliedAt() != null) {
            services.add(new OrderTimelineNode(invoice.issuedAt() == null ? "已申请开票" : "已开票", "DONE",
                    invoice.issuedAt() == null ? invoice.appliedAt() : invoice.issuedAt(), null, null));
        }
        for (var request : requests) {
            services.add(new OrderTimelineNode("售后 " + request.afterSaleNo(),
                    request.stage().equals("PENDING") ? "CURRENT" : "DONE", null, request.goods(), null));
        }
        return new OrderStatusNodes(current, List.copyOf(steps), List.copyOf(services));
    }

    private static List<String> warehouses(List<OrderWarehouseTask> tasks) {
        return tasks.stream().map(OrderWarehouseTask::warehouseName).filter(Objects::nonNull).distinct().toList();
    }

    private static BigDecimal remaining(OrderHead order, OrderCollectionsRead receivable, BigDecimal received) {
        if (receivable != null) {
            return receivable.receivableAmount().subtract(receivable.adjustedAmount())
                    .subtract(receivable.receivedAmount()).max(BigDecimal.ZERO);
        }
        return order.settlementMode() == OrderSettlementMode.CASH && received != null
                ? order.payableAmount().subtract(received).max(BigDecimal.ZERO) : null;
    }

    private static String paymentStatus(OrderHead order, boolean confirmed) {
        return confirmed ? "PAID" : order.paymentStatus().name();
    }

    private static String invoiceStatus(OrderHead order, OrderInvoiceRead facts, boolean pendingAfterSale) {
        if (facts != null && facts.issuedAt() != null) {
            return "ISSUED";
        }
        if (facts != null && facts.appliedAt() != null) {
            return "PENDING";
        }
        return pendingAfterSale || !order.displayStatus().name().equals("COMPLETED") ? "BLOCKED" : "NOT_APPLIED";
    }

    private static String discountSource(OrderHead order) {
        if (order.discountAmount().signum() <= 0) {
            return "NONE";
        }
        if ("SALES_ADJUST".equals(order.discountVersionSource())) {
            return "SALES_OVERRIDE";
        }
        return order.settlementMode() == OrderSettlementMode.CASH ? "CASH_DEFAULT" : "NONE";
    }

    private static Integer discountBps(OrderHead order) {
        return rateBps(order.discountRate());
    }

    private static Integer rateBps(BigDecimal rate) {
        return rate == null || rate.signum() < 0 || rate.compareTo(BigDecimal.ONE) > 0
                ? null : rate.movePointRight(4).intValue();
    }

    private static String deliveryStatus(String status) {
        return switch (status) {
            case "SHIPPED" -> "已发货";
            case "DELIVERED" -> "已送达";
            case "ACCEPTED" -> "已签收";
            case "EXCEPTION" -> "配送异常";
            default -> status;
        };
    }

    private static OrderFulfillmentStatus fulfillmentStatus(OrderDisplayStatus status) {
        return switch (status) {
            case PENDING_OUTBOUND -> OrderFulfillmentStatus.PENDING_OUTBOUND;
            case PARTIAL_OUTBOUND -> OrderFulfillmentStatus.PARTIAL_OUTBOUND;
            case PENDING_SIGN -> OrderFulfillmentStatus.PENDING_SIGN;
            case COMPLETED -> OrderFulfillmentStatus.COMPLETED;
            case PENDING_PAYMENT, PENDING_AUTHORIZATION, CANCELED, CLOSED -> null;
        };
    }

    private static String statusLabel(String status) {
        return switch (status) {
            case "PENDING_PAYMENT", "PENDING_PAY" -> "待付款";
            case "PENDING_AUTHORIZATION" -> "待账期授权";
            case "PENDING_OUTBOUND", "TO_SHIP" -> "待出库";
            case "PARTIAL_OUTBOUND", "PARTIAL_SHIPPED" -> "部分出库";
            case "SHIPPED" -> "待签收";
            case "PENDING_SIGN" -> "待签收";
            case "COMPLETED" -> "已完成";
            case "CANCELED", "CANCELLED" -> "已取消";
            case "CLOSED" -> "已关闭";
            default -> status;
        };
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
            throw BizException.forbidden("缺少订单列表全局数据权限");
        }
    }
}
