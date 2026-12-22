package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rigour.mall.credit.api.CreditRepayments;
import com.rigour.mall.credit.api.CreditRepayments.Payment;
import com.rigour.mall.credit.api.ReturnCredits;
import com.rigour.mall.foundation.BizException;
import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.support.TransactionTemplate;

/** 退货与整单收款共用同一预占，回调重试、回滚和异常输入均不能重复恢复额度。 */
class ReturnCreditsWorkflowTest extends AdminHttpTestSupport {
    @Autowired ReturnCredits returns;
    @Autowired CreditRepayments repayments;
    @Autowired TransactionTemplate tx;

    @Test
    void releaseOncePerReturnThenRepayOnlyRemainingDebt() throws Exception {
        jdbc.update("""
                INSERT INTO credit_account(id,club_code,credit_limit,used_amount,frozen_amount)
                VALUES (39601,'CLUB-39601',1000.00,150.00,11.00)
                """);
        jdbc.update("""
                INSERT INTO credit_reservation(id,order_no,account_id,reserved_amount)
                VALUES (39602,'DD39602',39601,100.00),(39603,'DD39603',39601,50.00)
                """);
        // 原有手工冲销流水保留真实业务号，既不能计入售后，也不能被新校验拦截。
        jdbc.update("""
                INSERT INTO credit_movement(id,account_id,order_no,biz_type,biz_no,delta_amount,after_used_amount)
                VALUES(39610,39601,'DD39611','RELEASE','DEV-CLEAR-DD39611',-10,150)
                """);
        assertThat(returns.find("DD39604", false)).isNull();
        assertThatThrownBy(() -> returns.find("DD39602", true)).isInstanceOf(IllegalStateException.class);
        var hold = tx.execute(status -> returns.find("DD39602", true));
        assertThat(hold.clubCode()).isEqualTo("CLUB-39601");
        assertThat(hold.reserved()).isEqualByComparingTo("100.00");
        assertThat(hold.released()).isZero();

        for (String bad : List.of("SH0", "SH01", "sh39604", "SH-TEST", "SH9223372036854775808")) {
            assertThatThrownBy(() -> release("DD39602", bad, "1")).isInstanceOf(BizException.class);
            assertThatThrownBy(() -> jdbc.update("""
                    INSERT INTO credit_movement(id,account_id,order_no,biz_type,biz_no,delta_amount,after_used_amount)
                    VALUES(39604,39601,'DD39602','RETURN_RELEASE',?,-1,149)
                    """, bad)).isInstanceOf(DataAccessException.class);
        }
        for (String amount : List.of("-1.00", "0", "0.001", "100.01")) {
            assertThatThrownBy(() -> release("DD39602", "SH39604", amount)).isInstanceOf(BizException.class);
        }
        tx.executeWithoutResult(status -> {
            returns.release("DD39602", "SH39604", BigDecimal.TEN);
            status.setRollbackOnly();
        });
        assertThat(used()).isEqualByComparingTo("150.00");
        assertThat(returns.find("DD39602", false).released()).isZero();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = pool.submit(() -> release("DD39602", "SH39604", "41.12"));
            var second = pool.submit(() -> release("DD39602", "SH39604", "41.12"));
            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);
        }
        assertThat(used()).isEqualByComparingTo("108.88");
        assertThat(returns.find("DD39602", false).released()).isEqualByComparingTo("41.12");
        assertThatThrownBy(() -> release("DD39602", "SH39604", "42.00")).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> release("DD39603", "SH39604", "41.12")).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> release("DD39602", "SH39605", "58.89")).isInstanceOf(BizException.class);
        release("DD39602", "SH39605", "8.88");
        var payment = new Payment("DD39602", "CLUB-39601", "AR39602", new BigDecimal("100"), new BigDecimal("50"));
        int closed = tx.execute(status -> repayments.release(List.of(payment), 10001));
        assertThat(closed).isOne();
        assertThat(used()).isEqualByComparingTo("50.00");
        release("DD39602", "SH39604", "41.12");
        assertThatThrownBy(() -> release("DD39602", "SH39606", "1.00")).isInstanceOf(BizException.class);
        release("DD39603", "SH39607", "50.00");
        assertThat(used()).isZero();
        assertThat(jdbc.queryForObject("SELECT frozen_amount FROM credit_account WHERE id=39601", BigDecimal.class))
                .isEqualByComparingTo("11");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM credit_reservation WHERE account_id=39601 AND status='RELEASED'",
                Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM credit_movement WHERE club_code='CLUB-39601' AND account_id=39601 AND biz_type<>'RELEASE'", Integer.class))
                .isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT SUM(delta_amount) FROM credit_movement WHERE club_code='CLUB-39601' AND account_id=39601 AND biz_type<>'RELEASE'", BigDecimal.class))
                .isEqualByComparingTo("-150");
    }

    private void release(String order, String afterSale, String amount) {
        tx.executeWithoutResult(status -> returns.release(order, afterSale, new BigDecimal(amount)));
    }

    private BigDecimal used() {
        return jdbc.queryForObject("SELECT used_amount FROM credit_account WHERE id=39601", BigDecimal.class);
    }
}
