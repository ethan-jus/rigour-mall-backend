package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

@Testcontainers
class SupplyMigrationTest {
    @Container static final MySQLContainer mysql = new MySQLContainer("mysql:8.4.13.1");

    @Test
    void upgradeKeepsWarehouseCoverageCustomRegionsAndEditedRoleGrants() {
        var source = new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
        Flyway.configure().dataSource(source).target("202612151010").load().migrate();
        var jdbc = new JdbcTemplate(source);
        jdbc.update("""
                INSERT INTO supply_warehouse (id, warehouse_code, name, iam_unit_id, owner_name, owner_account_id)
                VALUES (9001, 'UPGRADE', '升级前仓库', 9002, '原负责人', 9003)
                """);
        jdbc.update("INSERT INTO supply_warehouse_coverage (id, warehouse_id, region_code) VALUES (9004, 9001, '419001')");
        jdbc.update("""
                INSERT INTO sys_region (id, region_code, parent_code, name, level, enabled)
                VALUES (990001, '410311', '410300', '自定义名称', 3, 0)
                """);
        jdbc.update("UPDATE iam_role SET version = 2 WHERE code = 'SALES'");

        var upgrade = Flyway.configure().dataSource(source).target("202612151100").load();
        assertThat(upgrade.migrate().migrationsExecuted).isOne();
        assertThat(upgrade.migrate().migrationsExecuted).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT w.owner_name FROM supply_warehouse w
                JOIN supply_warehouse_coverage c ON c.warehouse_id = w.id
                JOIN sys_region r ON r.region_code = c.region_code
                WHERE w.id = 9001 AND w.owner_account_id = 9003 AND w.deleted = 0
                  AND r.region_code = '419001' AND r.parent_code = '410000' AND r.level = 2
                """, String.class)).isEqualTo("原负责人");
        assertThat(jdbc.queryForObject("""
                SELECT name FROM sys_region WHERE id = 990001 AND region_code = '410311' AND enabled = 0
                """, String.class)).isEqualTo("自定义名称");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM iam_role_grant g JOIN iam_role r ON r.id = g.role_id
                WHERE r.code = 'SALES' AND g.permission_id = 2121
                """, Integer.class)).isZero();
    }
}
