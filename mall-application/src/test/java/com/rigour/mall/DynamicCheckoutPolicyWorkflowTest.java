package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rigour.mall.credit.api.CreditGrants;
import com.rigour.mall.foundation.BizException;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.support.TransactionTemplate;

/** 同一版运营配置贯通 HTTP、MySQL 和经审批的授信开户事务。 */
class DynamicCheckoutPolicyWorkflowTest extends AdminHttpTestSupport {
    private static final String SETTINGS = "credit/account-rules";
    @Autowired TransactionTemplate tx;
    @Autowired CreditGrants grants;

    @Test
    void policyIsVersionedAndOnlyNewlyApprovedAccountsUseDefault() throws Exception {
        var client = new Browser();
        client.login("developer", BOOTSTRAP, 200);
        var settings = client.read(SETTINGS);
        assertThat(settings.get("cashDiscountEnabled").asBoolean()).isFalse();
        assertThat(settings.get("cashDiscount").decimalValue()).isEqualByComparingTo(BigDecimal.TEN);
        var modes = settings.get("modes").valueStream().map(m -> Map.of(
                "termCode", m.get("termCode").asString(), "name", m.get("name").asString(),
                "days", m.get("days").asInt(), "enabled", m.get("enabled").asBoolean(),
                "preferred", m.get("termCode").equals(settings.get("defaultTermCode")))).toList();
        var body = new HashMap<String, Object>();
        body.put("modes", modes);
        body.put("version", settings.get("version").asLong());
        body.put("cashDiscountEnabled", true);
        body.put("cashDiscount", "8.20");
        body.put("accountLimit", "12345.67");
        body.put("remindDays", 0);
        for (var bad : Map.of("cashDiscount", "8.277", "accountLimit", "-0.01", "remindDays", "3.5").entrySet()) {
            var invalid = new HashMap<>(body);
            invalid.put(bad.getKey(), bad.getValue());
            var problem = client.write("PUT", SETTINGS, invalid, 400);
            assertThat(problem.at("/errors/0/field").asString()).isEqualTo(bad.getKey());
            invalid.remove(bad.getKey());
            client.write("PUT", SETTINGS, invalid, 400);
        }
        for (var bad : new String[]{"0", "0.9", "0.99", "1.01", "8.27", "10.1"}) {
            var invalid = new HashMap<>(body);
            invalid.put("cashDiscount", bad);
            var problem = client.write("PUT", SETTINGS, invalid, 400);
            assertThat(problem.at("/errors/0/field").asString()).isEqualTo("cashDiscount");
            assertThat(problem.toString()).contains("75000024", "按 0.1 折递增");
        }
        for (var bad : new String[]{"-1", "0.5", "31"}) {
            var invalid = new HashMap<>(body);
            invalid.put("remindDays", bad);
            var problem = client.write("PUT", SETTINGS, invalid, 400);
            assertThat(problem.at("/errors/0/field").asString()).isEqualTo("remindDays");
        }
        assertThat(client.read(SETTINGS)).isEqualTo(settings);
        var saved = client.write("PUT", SETTINGS, body, 200);
        client.write("PUT", SETTINGS, body, 409);
        assertThat(saved.get("cashDiscountEnabled").asBoolean()).isTrue();
        assertThat(new BigDecimal(saved.get("cashDiscount").asString())).isEqualByComparingTo("8.20");
        assertThat(saved.get("remindDays").asInt()).isZero();
        var legacy = client.write("PUT", SETTINGS, Map.of("modes", modes, "version", saved.get("version").asLong()), 200);
        for (String key : new String[]{"cashDiscount", "cashDiscountEnabled", "accountLimit", "remindDays"}) {
            assertThat(legacy.get(key)).isEqualTo(saved.get(key));
        }
        for (String bad : new String[]{"cash_discount_enabled=2", "cash_discount=10.01", "cash_discount=NULL",
                "default_club_limit=-1", "warn_before_days=31"}) {
            assertThatThrownBy(() -> jdbc.update("UPDATE credit_risk_policy SET " + bad + " WHERE policy_version='ORDER-WARNING'"))
                    .isInstanceOf(DataAccessException.class);
        }
        assertThat(open("CLUB-61", null)).isEqualByComparingTo("12345.67");
        body.put("accountLimit", "0.00");
        body.put("version", legacy.get("version").asLong());
        for (var rate : new String[]{"1", "10.00", "8.3"}) {
            body.put("cashDiscount", rate);
            body.put("remindDays", 30);
            var updated = client.write("PUT", SETTINGS, body, 200);
            var reread = client.read(SETTINGS);
            assertThat(reread).isEqualTo(updated);
            assertThat(new BigDecimal(reread.get("cashDiscount").asString())).isEqualByComparingTo(rate);
            assertThat(reread.get("remindDays").asInt()).isEqualTo(30);
            body.put("version", updated.get("version").asLong());
        }
        // 旧客户端可同时传入关闭标记和原折数。保存响应与刷新都必须返回实际基础折数。
        body.put("cashDiscountEnabled", false);
        body.put("cashDiscount", "8");
        var off = client.write("PUT", SETTINGS, body, 200);
        assertThat(off.get("cashDiscountEnabled").asBoolean()).isFalse();
        assertThat(off.get("cashDiscount").decimalValue()).isEqualByComparingTo(BigDecimal.TEN);
        assertThat(client.read(SETTINGS)).isEqualTo(off);
        assertThat(open("CLUB-62", null)).isZero();
        assertThat(open("CLUB-63", BigDecimal.TEN)).isEqualByComparingTo("10.00");
        assertThatThrownBy(() -> open("CLUB-61", BigDecimal.ONE)).isInstanceOf(BizException.class);
        assertThat(jdbc.queryForObject("SELECT credit_limit FROM credit_account WHERE club_code='CLUB-61'", BigDecimal.class))
                .isEqualByComparingTo("12345.67");
    }

    private BigDecimal open(String club, BigDecimal limit) {
        return tx.execute(status -> grants.openApproved(club, limit, 10001));
    }
}
