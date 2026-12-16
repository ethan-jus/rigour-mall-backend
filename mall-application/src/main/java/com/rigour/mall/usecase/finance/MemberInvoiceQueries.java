package com.rigour.mall.usecase.finance;

import com.rigour.mall.customer.api.ClubDirectory.ClubInvoiceItem;
import com.rigour.mall.customer.api.ClubInvoiceReads;
import com.rigour.mall.finance.api.InvoiceStatus;
import com.rigour.mall.finance.api.MemberInvoiceRead;
import com.rigour.mall.finance.api.OrderFinanceReads;
import com.rigour.mall.identity.api.UserDirectory.UserInvoiceItem;
import com.rigour.mall.identity.api.UserInvoiceReads;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.TradeOrderReads;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** 档案按申请单展示开票历史，同一订单的不同申请须分别判断状态。 */
@Service
class MemberInvoiceQueries implements UserInvoiceReads, ClubInvoiceReads {
    private static final Logger LOG = LoggerFactory.getLogger(MemberInvoiceQueries.class);
    private final OrderFinanceReads finance;
    private final TradeOrderReads orders;

    MemberInvoiceQueries(OrderFinanceReads finance, TradeOrderReads orders) {
        this.finance = finance;
        this.orders = orders;
    }

    @Override
    public List<UserInvoiceItem> forUser(String userNo, long offset) {
        return page(userNo, null, offset, (row, numbers) -> new UserInvoiceItem(row.requestNo(), row.title(),
                row.totalAmount(), row.invoiceType(), status(row), row.createdAt(), numbers));
    }

    @Override
    public List<ClubInvoiceItem> forClub(String clubCode, long offset) {
        return page(null, clubCode, offset, (row, numbers) -> new ClubInvoiceItem(row.requestNo(), row.title(),
                row.totalAmount(), row.invoiceType(), status(row), row.createdAt(), numbers));
    }

    private <T> List<T> page(String userNo, String clubCode, long offset, BiFunction<MemberInvoiceRead, String, T> view) {
        var facts = finance.memberInvoices(userNo, clubCode, offset);
        var numbers = facts.stream().map(MemberInvoiceRead::orderNo).filter(Objects::nonNull).distinct().toList();
        var visible = numbers.isEmpty() ? Set.<String>of() : orders.heads(numbers).stream()
                .filter(order -> userNo != null ? userNo.equals(order.userNo()) : clubCode.equals(order.clubCode()))
                .map(OrderHead::orderNo).collect(Collectors.toSet());
        var grouped = facts.stream().collect(Collectors.groupingBy(
                MemberInvoiceRead::requestNo, LinkedHashMap::new, Collectors.toList()));
        LOG.info("档案开票查询 范围={} 分页起点={} 申请数={} 关联订单数={}",
                userNo == null ? "俱乐部" : "用户", offset, grouped.size(), visible.size());
        return grouped.values().stream().map(rows -> {
            var ordersForRequest = rows.stream().map(MemberInvoiceRead::orderNo).filter(Objects::nonNull)
                    .filter(visible::contains)
                    .distinct().collect(Collectors.joining(","));
            var effective = rows.stream().filter(row -> row.status() == InvoiceStatus.ISSUED).findFirst()
                    .orElseGet(() -> rows.stream().filter(row -> row.status() == InvoiceStatus.PENDING).findFirst()
                            .orElse(rows.getFirst()));
            return view.apply(effective, ordersForRequest.isEmpty() ? null : ordersForRequest);
        }).toList();
    }

    private static String status(MemberInvoiceRead row) {
        return Objects.requireNonNullElse(row.status(), InvoiceStatus.NOT_APPLIED).name();
    }
}
