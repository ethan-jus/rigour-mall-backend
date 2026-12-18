package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

@Testcontainers
class AfterSaleMigrationTest {
    @Container static final MySQLContainer mysql = new MySQLContainer("mysql:8.4.13.1");

    @Test
    void permissionConflictStopsBeforeChangingTables() {
        var source = new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
        Flyway.configure().dataSource(source).target("202612172031").load().migrate();
        var jdbc = new JdbcTemplate(source);
        jdbc.update("""
                INSERT INTO iam_permission (id, code, name, parent_id, scope_kind, sort_order)
                VALUES (28101, 'orders.existing', '已有权限', 1014, 'GLOBAL', 10)
                """);
        var upgrade = Flyway.configure().dataSource(source).target("202612181030").load();
        assertThatThrownBy(upgrade::migrate).hasRootCauseInstanceOf(java.sql.SQLException.class);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE()
                    AND table_name = 'aftersale_request_item' AND column_name = 'acceptance_item_id'
                """, Integer.class)).isZero();
    }
}
