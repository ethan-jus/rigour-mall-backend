package com.rigour.mall.usecase.trade;

import com.rigour.mall.trade.api.OrderPaymentStage;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;

/** 待还账期单先排逾期，按到期日升序，同日或未逾期保留下单时间和编号倒序。 */
final class MiniPendingCreditPage {
    private final long offset;
    private final int size;
    private final Comparator<OrderPaymentMatch> priority;
    private final PriorityQueue<OrderPaymentMatch> rows;

    MiniPendingCreditPage(long offset, int size, LocalDate today) {
        this.offset = offset;
        this.size = size;
        priority = Comparator.comparing((OrderPaymentMatch row) -> overdueDate(row, today))
                .thenComparing(row -> row.order().createdAt(), Comparator.reverseOrder())
                .thenComparing(row -> row.order().id(), Comparator.reverseOrder());
        rows = new PriorityQueue<>(priority.reversed());
    }

    /** 游标靠后的旧订单也可能逾期更久，每批只保留截至本页末尾所需的记录。 */
    void add(OrderPaymentMatch row) {
        rows.add(row);
        if (rows.size() > offset + size) rows.remove();
    }

    List<OrderPaymentMatch> rows() {
        return rows.stream().sorted(priority).skip(offset).limit(size).toList();
    }

    private static LocalDate overdueDate(OrderPaymentMatch row, LocalDate today) {
        var bill = row.receivable();
        if (row.order().paymentStage() != OrderPaymentStage.RELEASED || bill == null || bill.dueDate() == null
                || !bill.dueDate().isBefore(today)
                || !("OPEN".equals(bill.status()) || "PARTIAL_PAID".equals(bill.status()))
                || bill.receivedAmount().compareTo(bill.receivableAmount().subtract(bill.adjustedAmount())) >= 0) {
            return LocalDate.MAX;
        }
        return bill.dueDate();
    }
}
