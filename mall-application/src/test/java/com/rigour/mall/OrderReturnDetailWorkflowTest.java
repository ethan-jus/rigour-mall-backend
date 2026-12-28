package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;

import com.rigour.mall.finance.api.invoice.InvoiceProfile;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.usecase.aftersale.AfterSaleAccess;
import com.rigour.mall.usecase.aftersale.AfterSaleCommands;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Apply;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Check;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Closure;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Quality;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Return;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.ReturnMode;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Review;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Selection;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Type;
import com.rigour.mall.usecase.aftersale.AfterSaleQueries;
import com.rigour.mall.usecase.finance.InvoiceCommands;
import com.rigour.mall.usecase.finance.returns.SalesReturns;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** 一个订单三行，复核仓库验收、退款回执、订单 HTTP 详情及净额申请之间的一致性。 */
class OrderReturnDetailWorkflowTest extends PaidReturnFixture {
    @Autowired AfterSaleCommands commands;
    @Autowired AfterSaleQueries queries;
    @Autowired StaffPlatform staff;
    @Autowired SalesReturns returns;
    @Autowired InvoiceCommands invoices;

    @Test
    void separatesPartialUntouchedAndFullReturnsAndKeepsTheOriginalSubtotals() throws Exception {
        long warehouse = paidOrder(true);
        var actor = new Actor(staff.access("developer"), "127.0.0.1");
        var sales = AfterSaleAccess.admin(actor, null);
        var local = AfterSaleAccess.admin(actor, warehouse);
        var before = admin.read("trade/orders/" + order);
        assertThat(before.at("/payment/refunds").size()).isZero();
        assertThat(before.at("/payment/netReceivedAmount").asInt()).isEqualTo(240);
        inspectAndRefund(sales, local, 45401, 40, 0);
        inspectAndRefund(sales, local, 45403, 80, 40);
        var detail = admin.read("trade/orders/" + order);
        assertThat(detail.get("items").size()).isEqualTo(3);
        for (var item : detail.get("items")) {
            assertThat(item.get("subtotal").asInt()).isEqualTo(80);
            switch (item.get("orderItemId").asString()) {
                case "45301" -> {
                    assertThat(item.get("quantity").asInt()).isEqualTo(2);
                    assertThat(item.get("returnedQty").asInt()).isOne();
                }
                case "45302" -> {
                    assertThat(item.get("returnedQty").isNull()).isTrue();
                    assertThat(item.get("itemStatus").asString()).isEqualTo("SIGNED");
                }
                case "45303" -> {
                    assertThat(item.get("quantity").asInt()).isOne();
                    assertThat(item.get("returnedQty").asInt()).isOne();
                }
                default -> throw new AssertionError("非本单成交行");
            }
        }
        for (var request : detail.get("afterSales")) {
            assertThat(request.path("lines").size()).isOne();
            assertThat(request.path("shipping").size()).isOne();
            assertThat(request.at("/shipping/0/mode").asString()).isEqualTo("PICKUP");
            assertThat(request.at("/shipping/0/trackingNo").isNull()).isTrue();
            assertThat(request.at("/shipping/0/eventType").asString()).isEqualTo("RETURN_SHIP");
            assertThat(request.at("/lines/0/appliedQty").asInt()).isOne();
            assertThat(request.at("/lines/0/returnedQty").asInt()).isOne();
        }
        assertThat(detail.at("/payment/refunds").size()).isEqualTo(2);
        assertThat(detail.at("/payment/refundedAmount").asInt()).isEqualTo(120);
        assertThat(detail.at("/payment/refundingAmount").asInt()).isZero();
        assertThat(detail.at("/payment/netReceivedAmount").asInt()).isEqualTo(120);
        var next = commands.apply(sales, order, "again", form(45404)).afterSaleNo();
        var followup = admin.read("trade/orders/" + order);
        var active = followup.get("items").valueStream()
                .filter(i -> "45301".equals(i.get("orderItemId").asString())).findFirst().orElseThrow();
        assertThat(active.get("returnedQty").asInt()).isOne();
        assertThat(active.get("itemStatus").asString()).isEqualTo("PENDING_AFTER_SALE");
        commands.review(sales, order, next, "reject", new Review(1, false, "不符合退货条件"));
        var rejected = admin.read("trade/orders/" + order);
        assertThat(rejected.at("/payment/refundedAmount").asInt()).isEqualTo(120);
        var application = invoices.apply(45101, "invoice-remaining", List.of(order),
                new InvoiceProfile("个人", null, null, "VAT_NORMAL", null));
        assertThat(jdbc.queryForObject("SELECT applied_amount FROM finance_invoice_order WHERE request_no=? AND order_no=?",
                BigDecimal.class, application.requestNo(), order)).isEqualByComparingTo("120");
    }

    private Apply form(long line) {
        return new Apply(Type.RETURN_REFUND, "测试退货", null, List.of(new Selection(line, 1)), List.of());
    }

    private void inspectAndRefund(AfterSaleAccess sales, AfterSaleAccess local, long line, int amount, int previous) throws Exception {
        String no = commands.apply(sales, order, "apply-" + line, form(line)).afterSaleNo();
        commands.review(sales, order, no, "approve-" + line, new Review(1, true, null));
        commands.register(sales, order, no, "return-" + line, new Return(2, ReturnMode.PICKUP, null, null, "已交接", List.of()));
        var id = queries.detail(sales, order, no).items().getFirst().itemId();
        var check = new Check(3, id, 1, Quality.QUALIFIED, null, List.of());
        var result = commands.check(local, order, no, "check-" + line, check);
        assertThat(commands.check(local, order, no, "check-" + line, check)).isEqualTo(result);
        var attempt = returns.settle(order, no).attempt();
        assertThat(attempt.amount()).isEqualByComparingTo(BigDecimal.valueOf(amount));
        var pending = admin.read("trade/orders/" + order).get("payment");
        assertThat(pending.get("refundedAmount").asInt()).isEqualTo(previous);
        assertThat(pending.get("refundingAmount").asInt()).isEqualTo(amount);
        assertThat(pending.get("netReceivedAmount").asInt()).isEqualTo(240 - previous);
        var now = jdbc.queryForObject("SELECT UTC_TIMESTAMP(6)", java.time.LocalDateTime.class).toInstant(java.time.ZoneOffset.UTC);
        returns.confirm(attempt, "WX-TEST-" + line, now);
        returns.confirm(attempt, "WX-TEST-" + line, now);
        commands.close(sales, order, no, "close-" + line, new Closure(4, "确认完成"));
    }
}
