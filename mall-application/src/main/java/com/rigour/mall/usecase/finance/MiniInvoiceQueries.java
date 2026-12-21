package com.rigour.mall.usecase.finance;

import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.InvoiceStatus;
import com.rigour.mall.finance.api.invoice.FinanceInvoices;
import com.rigour.mall.finance.api.invoice.InvoiceAllocation;
import com.rigour.mall.finance.api.invoice.MiniInvoiceReads;
import com.rigour.mall.finance.api.invoice.MiniInvoiceRecord;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.identity.api.CheckoutBuyerReads;
import com.rigour.mall.integration.cos.CosObjectStorage;
import com.rigour.mall.trade.api.MemberOrders;
import com.rigour.mall.trade.api.OrderFulfillmentStatus;
import com.rigour.mall.trade.api.OrderPaymentCandidate;
import com.rigour.mall.trade.api.OrderReadFilters;
import com.rigour.mall.trade.api.OrderReadLine;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.SignedGoods;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.trade.api.TradeOrderReads.DeliveryReceipt;
import com.rigour.mall.usecase.finance.MiniInvoiceDetail.InvoiceOrder;
import com.rigour.mall.usecase.finance.MiniInvoiceDetail.Progress;
import com.rigour.mall.usecase.finance.MiniInvoiceDetail.Product;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 申请人取自登录会话。负责人查看门店订单的权限不能用来下载他人开票原件。 */
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class MiniInvoiceQueries {
    private static final Logger LOG = LoggerFactory.getLogger(MiniInvoiceQueries.class);
    private final CheckoutBuyerReads buyers;
    private final MiniInvoiceReads reads;
    private final FinanceInvoices invoices;
    private static final int BATCH = 100;
    private static final OrderReadFilters COMPLETED = new OrderReadFilters(null, List.of(), List.of(), null,
            OrderFulfillmentStatus.COMPLETED, null, null, null, null, null);
    private final TradeOrderReads orders;
    private final SignedGoods signedGoods;
    private final MemberOrders memberOrders;
    private final InvoiceEligibility eligibility;
    private final CosObjectStorage images;

    MiniInvoiceQueries(CheckoutBuyerReads buyers, MiniInvoiceReads reads, FinanceInvoices invoices,
                       TradeOrderReads orders, MemberOrders memberOrders, InvoiceEligibility eligibility,
                       CosObjectStorage images, SignedGoods signedGoods) {
        this.buyers = buyers;
        this.reads = reads;
        this.invoices = invoices;
        this.orders = orders;
        this.memberOrders = memberOrders;
        this.eligibility = eligibility;
        this.images = images;
        this.signedGoods = signedGoods;
    }

    /** 先按本人和已完成状态取游标批次，再核验账款及占用。仅加载目标页的商品明细。 */
    public PageResponse<MiniInvoiceCandidate> candidates(long buyerId, int page, int size) {
        PageResponse.validate(page, size);
        String userNo = userNo(buyerId);
        long offset = (page - 1L) * size;
        long total = 0;
        List<OrderHead> selected = new ArrayList<>();
        Map<String, BigDecimal> amounts = new HashMap<>();
        OrderPaymentCandidate last = null;
        while (true) {
            var rows = memberOrders.candidates(userNo, List.of(), COMPLETED,
                    last == null ? null : last.createdAt(), last == null ? 0 : last.id(), BATCH);
            if (rows.isEmpty()) break;
            var heads = orders.heads(rows.stream().map(OrderPaymentCandidate::orderNo).toList()).stream()
                    .filter(order -> userNo.equals(order.userNo())).toList();
            var decisions = eligibility.previewBatch(heads);
            for (var head : heads) {
                var decision = decisions.get(head.orderNo());
                if (decision.reason() != null) continue;
                if (total >= offset && selected.size() < size) {
                    selected.add(head);
                    amounts.put(head.orderNo(), decision.amount());
                }
                total++;
            }
            if (rows.size() < BATCH) break;
            last = rows.getLast();
        }
        var items = candidates(selected, amounts);
        LOG.info("小程序待申请开票 用户={} 页码={} 页长={} 总数={} 返回={}", buyerId, page, size, total, items.size());
        return PageResponse.of(items, total, page, size);
    }

    private List<MiniInvoiceCandidate> candidates(List<OrderHead> page, Map<String, BigDecimal> amounts) {
        if (page.isEmpty()) return List.of();
        var numbers = page.stream().map(OrderHead::orderNo).toList();
        var goods = lines(page.stream().map(OrderHead::id).toList());
        var receipts = orders.deliveryReceipts(numbers).stream().collect(Collectors.groupingBy(DeliveryReceipt::orderNo));
        var signed = signedGoods.lines(numbers).stream().collect(Collectors.groupingBy(SignedGoods.Line::orderNo));
        return page.stream().map(head -> {
            var items = goods.getOrDefault(head.id(), List.of());
            var accepted = acceptedAt(items, receipts.getOrDefault(head.orderNo(), List.of()),
                    signed.getOrDefault(head.orderNo(), List.of()));
            return new MiniInvoiceCandidate(head.orderNo(), head.clubCode(), utc(head.createdAt()), accepted,
                    head.payableAmount(), amounts.get(head.orderNo()), products(items));
        }).toList();
    }

    /** 只展示交易已核实的整单签收时间。异常、缺回执或明细不齐时不以完成时间代替。 */
    private static Instant acceptedAt(List<OrderReadLine> items, List<DeliveryReceipt> receipts,
                                      List<SignedGoods.Line> signed) {
        if (receipts.isEmpty() || items.stream().noneMatch(item -> "SALE".equals(item.itemKind()))) return null;
        record Key(String kind, long id) {}
        var quantities = new HashMap<Key, Long>();
        var batches = new HashMap<String, String>();
        Instant last = null;
        for (var line : signed) {
            if (line.signedQty() != line.dispatched() || line.acceptedAt() == null) return null;
            quantities.merge(new Key(line.itemKind(), line.sourceId()), (long) line.signedQty(), Long::sum);
            batches.put(line.shipmentNo(), line.acceptanceNo());
            if (last == null || line.acceptedAt().isAfter(last)) last = line.acceptedAt();
        }
        if (batches.size() != receipts.size() || quantities.size() != items.size()) return null;
        for (var receipt : receipts) {
            if (receipt.discrepancy() || !receipt.hasDetails() || receipt.acceptanceNo() == null
                    || !receipt.acceptanceNo().equals(batches.get(receipt.shipmentNo()))) return null;
        }
        for (var item : items) {
            if (quantities.getOrDefault(new Key(item.itemKind(), item.id()), 0L) != item.quantity()) return null;
        }
        return last;
    }

    public PageResponse<MiniInvoiceSummary> page(long buyerId, InvoiceStatus status, int page, int size) {
        PageResponse.validate(page, size);
        if (status == InvoiceStatus.NOT_APPLIED) {
            throw FinanceError.INVOICE_STATUS_INVALID.field("status");
        }
        String userNo = userNo(buyerId);
        long total = 0;
        long offset = (page - 1L) * size;
        List<MiniInvoiceSummary> items = new ArrayList<>();
        MiniInvoiceRecord last = null;
        while (true) {
            var rows = reads.scan(userNo, status, last == null ? null : last.createdAt(), last == null ? 0 : last.id(), BATCH);
            if (rows.isEmpty()) break;
            var allocations = invoices.allocations(rows.stream().map(MiniInvoiceRecord::requestNo).toList());
            var heads = heads(allocations);
            var grouped = allocations.stream().collect(Collectors.groupingBy(InvoiceAllocation::requestNo));
            for (var row : rows) {
                var group = grouped.getOrDefault(row.requestNo(), List.of());
                if (!authorized(userNo, row, group, heads)) {
                    LOG.warn("会员开票申请关联或分摊异常 申请={}", row.requestNo());
                    continue;
                }
                if (total >= offset && items.size() < size) {
                    items.add(summary(row, group.stream().map(InvoiceAllocation::orderNo).toList()));
                }
                total++;
            }
            if (rows.size() < BATCH) break;
            last = rows.getLast();
        }
        LOG.info("小程序查询开票记录 用户={} 状态={} 页码={} 页长={} 总数={} 返回={}",
                buyerId, status, page, size, total, items.size());
        return PageResponse.of(items, total, page, size);
    }

    public MiniInvoiceDetail detail(long buyerId, String requestNo) {
        String userNo = userNo(buyerId);
        var row = visible(userNo, requestNo);
        var items = invoices.allocations(List.of(row.requestNo()));
        var heads = heads(items);
        if (!authorized(userNo, row, items, heads)) throw unavailable();
        var goods = lines(heads.values().stream().map(OrderHead::id).toList());
        var lines = items.stream().map(item -> {
            var products = products(goods.getOrDefault(heads.get(item.orderNo()).id(), List.of()));
            var sales = products.stream().filter(product -> "SALE".equals(product.itemKind())).toList();
            return new InvoiceOrder(item.orderNo(), item.amount(), sales.isEmpty() ? null : sales.getFirst().productName(),
                    sales.isEmpty() ? null : sales.stream().mapToLong(Product::quantity).sum(),
                    sales.isEmpty() ? null : (long) sales.size(), products);
        }).toList();
        var history = reads.history(userNo, row.requestNo()).stream()
                .map(event -> new Progress(event.eventType(), utc(event.occurredAt()))).toList();
        LOG.info("小程序查看开票详情 用户={} 申请={} 状态={} 订单数={} 办理节点数={} 有原件={}",
                buyerId, row.requestNo(), row.status(), lines.size(), history.size(), row.fileName() != null);
        return new MiniInvoiceDetail(summary(row, items.stream().map(InvoiceAllocation::orderNo).toList()),
                row.taxNo(), row.receiveEmail(), utc(row.registeredAt()), row.fileName(),
                MiniInvoiceDetail.contentTypeOf(row.fileName()), row.fileSize(), utc(row.uploadedAt()),
                lines, history);
    }

    /** 同一查询快照验证申请人与订单，返回后再读私桶，避免下载期间持有数据库连接。 */
    public MiniInvoiceRecord original(long buyerId, String requestNo) {
        String userNo = userNo(buyerId);
        var row = visible(userNo, requestNo);
        if (row.status() != InvoiceStatus.ISSUED || row.fileName() == null || row.fileRef() == null) {
            throw FinanceError.INVOICE_ORIGINAL_MISSING.exception();
        }
        var items = invoices.allocations(List.of(row.requestNo()));
        if (!authorized(userNo, row, items, heads(items))) throw unavailable();
        return row;
    }

    private String userNo(long buyerId) {
        var buyer = buyers.findActiveBuyer(buyerId);
        if (buyer == null || buyer.userNo() == null || buyer.userNo().isBlank()) {
            throw FinanceError.INVOICE_MEMBER_FORBIDDEN.exception();
        }
        return buyer.userNo();
    }

    private MiniInvoiceRecord visible(String userNo, String requestNo) {
        if (requestNo == null || requestNo.isBlank() || requestNo.length() > 32) {
            throw unavailable();
        }
        return reads.rows(userNo, null, requestNo, 0, 1).stream().findFirst()
                .orElseThrow(MiniInvoiceQueries::unavailable);
    }

    private Map<Long, List<OrderReadLine>> lines(List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        return orders.linesByOrders(ids).stream().collect(Collectors.groupingBy(OrderReadLine::orderId));
    }

    private List<Product> products(List<OrderReadLine> lines) {
        return lines.stream().map(line -> new Product(line.itemKind(), line.productName(), line.skuSpec(),
                        line.coverFileKey() == null ? null : images.publicImageUrl(line.coverFileKey()).orElse(null),
                        line.quantity(), line.baseUnitSnapshot(), line.saleQuantity(), line.saleUnit(), line.packQty(),
                        line.saleProductNo() == null || line.saleProductNo().isBlank() ? null : line.saleProductNo()))
                .toList();
    }

    /** 列表及历史关联订单分批核验，限制每次向交易模块提交的编号数。 */
    private Map<String, OrderHead> heads(List<InvoiceAllocation> items) {
        var numbers = items.stream().map(InvoiceAllocation::orderNo).distinct().toList();
        Map<String, OrderHead> heads = new HashMap<>();
        for (int i = 0; i < numbers.size(); i += BATCH) {
            var batch = numbers.subList(i, Math.min(i + BATCH, numbers.size()));
            for (var head : orders.heads(batch)) heads.put(head.orderNo(), head);
        }
        return heads;
    }

    /** 历史申请逐张核对申请人、主体、唯一关联和分摊总额，单张异常不影响同页其他申请。 */
    private static boolean authorized(String userNo, MiniInvoiceRecord row, List<InvoiceAllocation> items,
                                      Map<String, OrderHead> heads) {
        if (items.isEmpty() || items.size() > 50
                || items.stream().map(InvoiceAllocation::orderNo).distinct().count() != items.size()) return false;
        BigDecimal amount = BigDecimal.ZERO;
        for (var item : items) {
            var head = heads.get(item.orderNo());
            if (head == null || !userNo.equals(head.userNo()) || !Objects.equals(row.clubCode(), head.clubCode())
                    || !row.requestNo().equals(item.requestNo()) || item.amount().signum() <= 0) return false;
            amount = amount.add(item.amount());
        }
        return amount.compareTo(row.totalAmount()) == 0;
    }

    private static MiniInvoiceSummary summary(MiniInvoiceRecord row, List<String> numbers) {
        return new MiniInvoiceSummary(row.requestNo(), utc(row.createdAt()), row.clubCode(), row.title(),
                row.invoiceType(), row.totalAmount(), row.status(), row.printedNo(), utc(row.issuedAt()),
                row.fileName() != null, numbers);
    }

    private static Instant utc(LocalDateTime time) {
        return time == null ? null : time.toInstant(ZoneOffset.UTC);
    }

    private static BizException unavailable() {
        return FinanceError.INVOICE_APPLICATION_UNAVAILABLE.exception();
    }
}
