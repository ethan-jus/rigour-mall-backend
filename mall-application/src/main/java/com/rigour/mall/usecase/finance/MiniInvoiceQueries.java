package com.rigour.mall.usecase.finance;

import com.rigour.mall.finance.api.InvoiceStatus;
import com.rigour.mall.finance.api.invoice.FinanceInvoices;
import com.rigour.mall.finance.api.invoice.InvoiceAllocation;
import com.rigour.mall.finance.api.invoice.MiniInvoiceReads;
import com.rigour.mall.finance.api.invoice.MiniInvoiceRecord;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.identity.api.CheckoutBuyerReads;
import com.rigour.mall.trade.api.OrderGoodsSummary;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.usecase.finance.MiniInvoiceDetail.InvoiceOrder;
import com.rigour.mall.usecase.finance.MiniInvoiceDetail.Progress;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 申请人取自登录会话。负责人查看门店订单的权限不能用来下载他人开票原件。 */
@Service
@Transactional(readOnly = true)
public class MiniInvoiceQueries {
    private static final Logger LOG = LoggerFactory.getLogger(MiniInvoiceQueries.class);
    private final CheckoutBuyerReads buyers;
    private final MiniInvoiceReads reads;
    private final FinanceInvoices invoices;
    private final TradeOrderReads orders;

    MiniInvoiceQueries(CheckoutBuyerReads buyers, MiniInvoiceReads reads, FinanceInvoices invoices,
                       TradeOrderReads orders) {
        this.buyers = buyers;
        this.reads = reads;
        this.invoices = invoices;
        this.orders = orders;
    }

    public PageResponse<MiniInvoiceSummary> page(long buyerId, InvoiceStatus status, int page, int size) {
        PageResponse.validate(page, size);
        if (status == InvoiceStatus.NOT_APPLIED) {
            throw BizException.badRequest("status", "请选择待开票或已开票");
        }
        String userNo = userNo(buyerId);
        long total = reads.count(userNo, status);
        long offset = (page - 1L) * size;
        var rows = offset >= total ? List.<MiniInvoiceRecord>of() : reads.rows(userNo, status, null, offset, size);
        var numbers = allocations(rows, userNo);
        var items = rows.stream().map(row -> summary(row, numbers.get(row.requestNo()))).toList();
        LOG.info("小程序查询开票记录 用户={} 状态={} 页码={} 页长={} 总数={} 返回={}",
                buyerId, status, page, size, total, items.size());
        return PageResponse.of(items, total, page, size);
    }

    public MiniInvoiceDetail detail(long buyerId, String requestNo) {
        String userNo = userNo(buyerId);
        var row = visible(userNo, requestNo);
        var items = invoices.allocations(List.of(row.requestNo()));
        var heads = authorizedHeads(userNo, List.of(row), items);
        var goods = orders.goods(heads.values().stream().map(OrderHead::id).toList()).stream()
                .collect(Collectors.toMap(OrderGoodsSummary::orderId, Function.identity()));
        var lines = items.stream().map(item -> {
            var product = goods.get(heads.get(item.orderNo()).id());
            return new InvoiceOrder(item.orderNo(), item.amount(), product == null ? null : product.productName(),
                    product == null ? null : product.quantity(), product == null ? null : product.lineCount());
        }).toList();
        var history = reads.history(userNo, row.requestNo()).stream()
                .map(event -> new Progress(event.eventType(), utc(event.occurredAt()))).toList();
        LOG.info("小程序查看开票详情 用户={} 申请={} 状态={} 订单数={} 办理节点数={} 有原件={}",
                buyerId, row.requestNo(), row.status(), lines.size(), history.size(), row.fileName() != null);
        return new MiniInvoiceDetail(summary(row, items.stream().map(InvoiceAllocation::orderNo).toList()),
                row.taxNo(), row.receiveEmail(), utc(row.registeredAt()), row.fileName(), utc(row.uploadedAt()),
                lines, history);
    }

    /** 同一查询快照验证申请人与订单，返回后再读私桶，避免下载期间持有数据库连接。 */
    public MiniInvoiceRecord original(long buyerId, String requestNo) {
        String userNo = userNo(buyerId);
        var row = visible(userNo, requestNo);
        if (row.status() != InvoiceStatus.ISSUED || row.fileName() == null || row.fileRef() == null) {
            throw BizException.notFound("当前发票原件尚未提供");
        }
        authorizedHeads(userNo, List.of(row), invoices.allocations(List.of(row.requestNo())));
        return row;
    }

    private String userNo(long buyerId) {
        var buyer = buyers.findActiveBuyer(buyerId);
        if (buyer == null || buyer.userNo() == null || buyer.userNo().isBlank()) {
            throw BizException.forbidden("当前会员无法查询开票记录");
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

    private Map<String, List<String>> allocations(List<MiniInvoiceRecord> rows, String userNo) {
        if (rows.isEmpty()) {
            return Map.of();
        }
        var items = invoices.allocations(rows.stream().map(MiniInvoiceRecord::requestNo).toList());
        authorizedHeads(userNo, rows, items);
        return items.stream().collect(Collectors.groupingBy(InvoiceAllocation::requestNo,
                Collectors.mapping(InvoiceAllocation::orderNo, Collectors.toList())));
    }

    /** 合开申请中若存在他人订单、跨主体或断开的关联，不得仅凭申请单号披露整张票据。 */
    private Map<String, OrderHead> authorizedHeads(String userNo, List<MiniInvoiceRecord> rows,
                                                   List<InvoiceAllocation> items) {
        var byRequest = rows.stream().collect(Collectors.toMap(MiniInvoiceRecord::requestNo, Function.identity()));
        if (items.stream().map(InvoiceAllocation::requestNo).distinct().count() != rows.size()) {
            throw unavailable();
        }
        var heads = orders.heads(items.stream().map(InvoiceAllocation::orderNo).distinct().toList()).stream()
                .collect(Collectors.toMap(OrderHead::orderNo, Function.identity()));
        for (var item : items) {
            var head = heads.get(item.orderNo());
            var request = byRequest.get(item.requestNo());
            if (head == null || request == null || !userNo.equals(head.userNo())
                    || !Objects.equals(request.clubCode(), head.clubCode())) {
                throw unavailable();
            }
        }
        return heads;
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
        return BizException.notFound("开票申请不存在或无权查看");
    }
}
