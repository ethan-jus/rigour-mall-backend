package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

/** 联调脚本、导入和后台任务即使绕过结算接口，也必须遵守相同的订单编号规则。 */
@Testcontainers
class OrderNumberConstraintTest {
    @Container static final MySQLContainer mysql = new MySQLContainer("mysql:8.4.13.1");

    private static final String INSERT = """
            INSERT INTO trade_order (id, order_no, order_type, pay_mode, user_no, goods_amount, payable_amount, status)
            VALUES (?, ?, 'PERSONAL', 'CASH', 'TEST-BUYER', 1, 1, 'PENDING_PAY')
            """;

    @Test
    void databaseChecksExactOrderNumberOnInsertAndUpdate() {
        var source = new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
        Flyway.configure().dataSource(source).load().migrate();
        var jdbc = new JdbcTemplate(source);
        for (var invalid : new String[] {"QA-11", "DD-11", "DD12", "DD011", "dd11", "Dd11", "DD11 ", "ＤＤ11"}) {
            assertThatThrownBy(() -> jdbc.update(INSERT, 11, invalid))
                    .isInstanceOf(DataAccessException.class).hasMessageContaining("chk_trade_order_number");
        }
        assertThatThrownBy(() -> jdbc.update(INSERT, 0, "DD0"))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("chk_trade_order_number");
        assertThatThrownBy(() -> jdbc.update(INSERT, "9223372036854775808", "DD9223372036854775808"))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("chk_trade_order_id_limit");
        assertThat(jdbc.update(INSERT, 11, "DD11")).isOne();
        assertThat(jdbc.update(INSERT, Long.MAX_VALUE, "DD" + Long.MAX_VALUE)).isOne();
        assertThatThrownBy(() -> jdbc.update("UPDATE trade_order SET order_no = 'DD12', deleted = 1 WHERE id = 11"))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("chk_trade_order_number");
        assertThatThrownBy(() -> jdbc.update("UPDATE trade_order SET id = 12 WHERE id = 11"))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("chk_trade_order_number");
        assertThat(jdbc.update("UPDATE trade_order SET status = 'CANCELLED' WHERE id = 11 AND deleted = 0")).isOne();
        assertThat(jdbc.queryForObject("SELECT order_no FROM trade_order WHERE id = 11", String.class)).isEqualTo("DD11");
    }
}
