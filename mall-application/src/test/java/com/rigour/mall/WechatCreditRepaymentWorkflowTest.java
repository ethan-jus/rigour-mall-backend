package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rigour.mall.finance.api.PaymentTransactions;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.usecase.finance.ledger.CreditWechatSettlement;
import com.rigour.mall.usecase.payment.WechatPaymentSettlement;
import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDateTime;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

/** 实际应收、授信及支付流水，渠道到账使用虚构凭据。 */
class WechatCreditRepaymentWorkflowTest extends AdminHttpTestSupport {
    @Autowired CreditWechatSettlement credit;
    @Autowired PaymentTransactions payments;
    @Autowired WechatPaymentSettlement settlement;
    @Autowired TradeOrderReads orders;
    @Autowired TransactionTemplate tx;

    @Test
    void netRepaymentBlocksManualCollectionAndReleasesOnlyOnce() throws Exception {
        CreditRepaymentWorkflowTest.seed(jdbc);
        jdbc.update("""
                INSERT INTO aftersale_request(id,aftersale_no,order_no,user_no,club_code,aftersale_type,status,reason_code)
                VALUES (79910,'SH-RC-1','DD79501','RC-USER','RC-1','RETURN_REFUND','PENDING_REVIEW','QA')
                """);
        var returning = orders.find("DD79501");
        assertThatThrownBy(() -> tx.execute(status -> credit.lockAmount(returning)))
                .isInstanceOf(BizException.class).hasMessageContaining("退货申请处理中");
        var order = orders.find("DD79502");
        var paid = jdbc.queryForObject("SELECT UTC_TIMESTAMP(6)", LocalDateTime.class);
        tx.executeWithoutResult(status -> {
            assertThat(credit.lockAmount(order)).isEqualTo(9000);
            assertThat(payments.insert(new PaymentTransactions.NewTxn(81620, "ZF81620", order.orderNo(),
                    "WECHAT", "CNY", 1, BigDecimal.valueOf(90), paid.plusMinutes(15)))).isOne();
        });
        assertThat(payments.expiredRepayments(0, 20)).isEmpty();
        assertThatThrownBy(() -> tx.execute(status -> credit.lockAmount(order))).isInstanceOf(BizException.class);
        var browser = new Browser();
        var auth = browser.write("POST", "auth/login", Map.of("username", "developer", "password", BOOTSTRAP), 200);
        var request = HttpRequest.newBuilder(uri("finance/receivables/AR79702/confirm"))
                .header("Authorization", "Bearer " + auth.get("accessToken").asString())
                .header("Content-Type", "application/json").header("Idempotency-Key", "credit-test-pending")
                .POST(HttpRequest.BodyPublishers.ofString(
                        json.writeValueAsString(Map.of("transactionNo", "BANK-001", "amount", 90, "version", 1))))
                .build();
        var response = HttpClient.newHttpClient().send(request,
                HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(409);
        assertThat(response.body()).contains("72000225");
        settlement.confirmPaid(order.orderNo(), "ZF81620", "WX81620", paid);
        settlement.confirmPaid(order.orderNo(), "ZF81620", "WX81620", paid);
        assertThat(payments.find("ZF81620").status()).isEqualTo("SUCCEEDED");
        assertThat(jdbc.queryForObject("SELECT received_amount FROM finance_receivable WHERE order_no='DD79502'",
                Integer.class)).isEqualTo(90);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_receipt", Integer.class)).isOne();
        assertThat(jdbc.queryForObject("SELECT used_amount FROM credit_account WHERE id=79401", Integer.class))
                .isEqualTo(170);
        assertThat(orders.find(order.orderNo()).workflowStatus()).isEqualTo(order.workflowStatus());
        verifyExceptions(paid);
        assertThatThrownBy(() -> tx.execute(status -> credit.lockAmount(order))).isInstanceOf(BizException.class);
    }

    private void verifyExceptions(LocalDateTime paid) {
        // 四号订单对应的授信账户仅有 119 元，核销 120 元必须回滚。三号支付超过有效窗口。
        tx.executeWithoutResult(status -> {
            assertThat(credit.lockAmount(orders.find("DD79504"))).isEqualTo(12000);
            payments.insert(new PaymentTransactions.NewTxn(81621, "ZF81621", "DD79504",
                    "WECHAT", "CNY", 1, BigDecimal.valueOf(120), paid.plusMinutes(15)));
            assertThat(credit.lockAmount(orders.find("DD79503"))).isEqualTo(12000);
            payments.insert(new PaymentTransactions.NewTxn(81622, "ZF81622", "DD79503",
                    "WECHAT", "CNY", 1, BigDecimal.valueOf(120), paid.minusMinutes(2)));
        });
        assertThat(payments.expiredRepayments(0, 20)).extracting(PaymentTransactions.Txn::txnNo)
                .containsExactly("ZF81622");
        settlement.confirmPaid("DD79504", "ZF81621", "WX81621", paid);
        settlement.confirmPaid("DD79503", "ZF81622", "WX81622", paid);
        assertThat(payments.find("ZF81621").status()).isEqualTo("RECONCILE_NEEDED");
        assertThat(payments.find("ZF81622").status()).isEqualTo("RECONCILE_NEEDED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_receipt", Integer.class)).isOne();
        assertThat(jdbc.queryForObject("SELECT used_amount FROM credit_account WHERE id=79402", Integer.class))
                .isEqualTo(119);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_receivable WHERE status='PAID' "
                + "AND order_no IN ('DD79503','DD79504')", Integer.class)).isZero();
    }
}
