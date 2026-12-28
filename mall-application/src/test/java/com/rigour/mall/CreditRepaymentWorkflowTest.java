package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rigour.mall.credit.api.CreditRepayments;
import com.rigour.mall.credit.api.CreditRepayments.Payment;
import com.rigour.mall.foundation.BizException;
import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** 真实 HTTP、MySQL 和 Redis 验证财务全额核销、原单占额释放与重复请求。 */
class CreditRepaymentWorkflowTest extends AdminHttpTestSupport {
    @Autowired CreditRepayments repayments;
    @Autowired TransactionTemplate transactions;
    private final HttpClient client = HttpClient.newHttpClient();

    @Test
    void settlementIsAtomicAndCreditsEachRemainingReservationOnce() throws Exception {
        var auth = new Browser().write("POST", "auth/login", Map.of("username", "developer", "password", BOOTSTRAP), 200);
        String token = auth.get("accessToken").asString();
        seed(jdbc);
        var items = List.of(item(2, 90), item(3, 120), item(1, 120), item(4, 120));
        var request = Map.of("items", items);
        // 最后一个账户只有 119，第二个账户失败时整批收款与第一个账户都必须回滚。
        post(token, "batch-confirm", "before", request, 409);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_receipt", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM credit_movement WHERE order_no LIKE 'DD7950%'", Integer.class)).isZero();
        assertThat(used(1)).isEqualTo(260);
        jdbc.update("UPDATE credit_account SET used_amount=120 WHERE id=79402");
        // 合同金额应与原订单一致。即便误填的 90 元恰好等于调减后的应收余额，也不能整批放行。
        jdbc.update("UPDATE contract_order_agreement SET contract_amount=90 WHERE order_no='DD79502'");
        post(token, "batch-confirm", "wrong-signed-amount", request, 409);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_receipt", Integer.class)).isZero();
        assertThat(used(1)).isEqualTo(260);
        assertThat(used(2)).isEqualTo(120);
        jdbc.update("UPDATE contract_order_agreement SET contract_amount=120 WHERE order_no='DD79502'");
        // 账款版本没有变化，提交前新增的在办退货仍须拦住整批，不能先释放其他订单的授信。
        jdbc.update("""
                INSERT INTO aftersale_request(id,aftersale_no,order_no,user_no,club_code,aftersale_type,status,reason_code)
                VALUES (79910,'SH-RC-1','DD79501','RC-USER','RC-1','EXCHANGE','APPROVED','QA'),
                       (79911,'SH-RC-4','DD79504','RC-USER','RC-2','RETURN_REFUND','INSPECTING','QA')
                """);
        jdbc.update("""
                INSERT INTO aftersale_request_item(id,aftersale_no,order_item_id,sku_code,applied_qty,progress)
                VALUES (79912,'SH-RC-1',1,'SKU-EX',1,'WAITING'),(79913,'SH-RC-4',4,'SKU-RE',1,'DONE')
                """);
        post(token, "batch-confirm", "returning", request, 409);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_receipt", Integer.class)).isZero();
        assertThat(used(1)).isEqualTo(260);
        assertThat(used(2)).isEqualTo(120);
        jdbc.update("UPDATE aftersale_request SET status='CANCELLED' WHERE id=79911");
        post(token, "batch-confirm", "after", request, 200);
        post(token, "batch-confirm", "after", request, 200);
        post(token, "batch-confirm", "other", request, 409);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_receipt", Integer.class)).isEqualTo(4);
        // 第一户另有 50 元占用和 10 元冻结。3 号历史订单未占授信，不生成还款额度流水。
        var first = new Payment("DD79501", "RC-1", "AR79701", BigDecimal.valueOf(120), BigDecimal.valueOf(120));
        transactions.executeWithoutResult(status -> assertThat(repayments.release(List.of(first), 711L)).isZero());
        assertThat(used(1)).isEqualTo(50);
        assertThat(used(2)).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM credit_account WHERE id IN (79401,79402)
                    AND frozen_amount=10 AND version=2 AND updated_by IS NOT NULL AND status='FROZEN'
                """, Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM credit_reservation WHERE order_no LIKE 'DD7950%' AND status='RELEASED'
                    AND released_amount=reserved_amount AND version=2 AND updated_by IS NOT NULL
                """, Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForList("""
                SELECT CONCAT(order_no,'/',biz_no,'/',delta_amount,'/',after_used_amount)
                FROM credit_movement m WHERE biz_type='REPAY' AND created_by=updated_by
                  AND EXISTS (SELECT 1 FROM credit_account a WHERE a.club_code=m.club_code AND a.id=m.account_id)
                ORDER BY order_no
                """, String.class)).containsExactly("DD79501/AR79701/-120.00/140.00",
                "DD79502/AR79702/-90.00/50.00", "DD79504/AR79704/-120.00/0.00");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM credit_movement WHERE order_no LIKE 'DD7950%'", Integer.class)).isEqualTo(3);
    }

    @Test
    void rejectsOrphanedReservationAndWrongClubWithoutChangingCredit() {
        var amount = BigDecimal.valueOf(60);
        var paid = new Payment("DD79900", "RC-A", "AR79900", amount, amount);
        jdbc.update("INSERT INTO credit_account(id,club_code,credit_limit,used_amount) VALUES(79901,'RC-B',200,60)");
        jdbc.update("""
                INSERT INTO credit_movement(id,account_id,order_no,biz_type,biz_no,delta_amount,after_used_amount)
                VALUES (79902,79901,'DD79900','RESERVE','DD79900',60,60)
                """);
        assertConflict(paid);
        jdbc.update("""
                INSERT INTO credit_reservation(id,account_id,order_no,reserved_amount)
                VALUES (79903,79901,'DD79900',60)
                """);
        assertConflict(paid);
        assertThat(jdbc.queryForObject("SELECT used_amount FROM credit_account WHERE id=79901", Integer.class))
                .isEqualTo(60);
    }

    private void assertConflict(Payment paid) {
        assertThatThrownBy(() -> transactions.executeWithoutResult(status -> repayments.release(List.of(paid), 711L)))
                .isInstanceOf(BizException.class).hasMessageContaining("授信占额");
    }

    static void seed(JdbcTemplate jdbc) {
        jdbc.update("""
                INSERT INTO credit_account(id,club_code,credit_limit,used_amount,frozen_amount,status)
                VALUES(79401,'RC-1',800,260,10,'FROZEN'),(79402,'RC-2',500,119,10,'FROZEN')
                """);
        for (int i = 1; i <= 4; i++) {
            int orderId = 79500 + i;
            String no = "DD" + orderId;
            String club = i == 4 ? "RC-2" : "RC-1";
            jdbc.update("""
                    INSERT INTO trade_order(id,order_no,order_type,pay_mode,user_no,club_code,goods_amount,discount_amount,
                        payable_amount,status,pay_expire_at,current_price_version_no,freight_amount,credit_term_code,credit_term_days)
                    VALUES (?,?,'CLUB','CREDIT','RC-USER',?,120,0,120,'COMPLETED',UTC_TIMESTAMP(6),1,0,'NET30',30)
                    """, orderId, no, club);
            jdbc.update("""
                    INSERT INTO trade_order_price_version(id,order_no,version_no,source_type,original_amount,discount_rate,adjusted_amount)
                    VALUES (?,?,1,'SYSTEM_QUOTE',120,1,120)
                    """, 79600 + i, no);
            jdbc.update("""
                    INSERT INTO finance_receivable(id,receivable_no,order_no,club_code,receivable_amount,adjusted_amount,due_date)
                    SELECT ?,?,o.order_no,o.club_code,o.payable_amount,?,DATE(o.created_at + INTERVAL 8 HOUR) + INTERVAL 30 DAY
                    FROM trade_order o WHERE o.id=?
                    """, 79700 + i, "AR" + (79700 + i), i == 2 ? 30 : 0, orderId);
            // 二号账款虽已调减 30 元，原签约金额仍为 120 元。
            jdbc.update("""
                    INSERT INTO contract_order_agreement(id,contract_no,order_no,club_code,template_code,template_version_no,
                        contract_amount,credit_days,due_date,status,signed_at,signer_user_no,sign_mode,signature_image,signed_pdf)
                    SELECT ?,CONCAT('HT',o.id),o.order_no,o.club_code,'CT-30',1,o.payable_amount,o.credit_term_days,
                        DATE(o.created_at + INTERVAL 8 HOUR) + INTERVAL 30 DAY,'SIGNED',o.created_at - INTERVAL 1 SECOND,
                        o.user_no,'HANDWRITING',JSON_OBJECT('file_key',CONCAT('test/HT',o.id,'.png'),'url',''),
                        JSON_OBJECT('file_key',CONCAT('test/HT',o.id,'.pdf'),'url','')
                    FROM trade_order o WHERE o.id=?
                    """, 79300 + i, orderId);
            if (i != 3) jdbc.update("""
                    INSERT INTO credit_reservation(id,account_id,order_no,reserved_amount,released_amount,status)
                    VALUES (?,?,?,120,?,?)
                    """, 79800 + i, i == 4 ? 79402 : 79401, no, i == 2 ? 30 : 0, i == 2 ? "PARTIAL_RELEASED" : "RESERVED");
        }
    }

    private Integer used(long index) {
        return jdbc.queryForObject("SELECT used_amount FROM credit_account WHERE id=?", Integer.class, 79400 + index);
    }

    private static Map<String, Object> item(int index, int amount) {
        return Map.of("receivableNo", "AR" + (79700 + index), "transactionNo", "BANK-RC-" + index,
                "amount", amount, "version", 1);
    }

    private void post(String token, String route, String key, Object body, int status) throws Exception {
        var req = HttpRequest.newBuilder(uri("finance/receivables/" + route))
                .header("Authorization", "Bearer " + token).header("Content-Type", "application/json")
                .header("Idempotency-Key", "credit-test-" + key)
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build();
        var result = client.send(req, HttpResponse.BodyHandlers.ofString());
        assertThat(result.statusCode()).as(result.body()).isEqualTo(status);
    }
}
