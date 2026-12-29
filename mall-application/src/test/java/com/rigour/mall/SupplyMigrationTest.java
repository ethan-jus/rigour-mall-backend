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

        Flyway.configure().dataSource(source).target("202612161704").load().migrate();
        jdbc.update("""
                INSERT INTO supply_stock_plan (id,plan_no,warehouse_id,plan_month,applicant_id)
                VALUES (9100,'BH-OLD',9001,'2026-12',9003)
                """);
        jdbc.update("""
                INSERT INTO supply_fulfillment_task (id,task_no,order_no,warehouse_id)
                VALUES (9101,'CK-OLD','DD-OLD',9001)
                """);
        jdbc.update("""
                INSERT INTO supply_shipment (id,shipment_no,task_id,order_no,warehouse_id,shipped_at)
                VALUES (9102,'PS-OLD',9101,'DD-OLD',9001,UTC_TIMESTAMP(6))
                """);
        jdbc.update("""
                INSERT INTO supply_shipment_item (id,shipment_id,sku_id,is_gift,shipped_qty)
                VALUES (9103,9102,8101,1,1)
                """);
        var fulfillment = Flyway.configure().dataSource(source).target("202612161707").load();
        assertThat(fulfillment.migrate().migrationsExecuted).isOne();
        assertThat(fulfillment.migrate().migrationsExecuted).isZero();
        assertThat(jdbc.queryForObject("SELECT applicant_id FROM supply_stock_plan WHERE id=9100", Long.class))
                .isEqualTo(9003L);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM supply_shipment_item
                WHERE id=9103 AND is_gift=1 AND order_item_id IS NULL AND order_gift_id IS NULL
                """, Integer.class)).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM supply_fulfillment_line", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM iam_role_grant WHERE permission_id=2117",
                Integer.class)).isZero();

        verifyCustomerAcceptancePermission(source, jdbc);
        verifyUrgentPlanApproval(source, jdbc);
    }

    private void verifyUrgentPlanApproval(DriverManagerDataSource source, JdbcTemplate jdbc) {
        Flyway.configure().dataSource(source).target("202612291110").load().migrate();
        jdbc.update("""
                INSERT INTO supply_stock_plan (id, plan_no, warehouse_id, plan_month, status, applicant_id)
                VALUES (9201, 'AUTO', 9001, '2026-12', 'PENDING_REVIEW', NULL),
                       (9202, 'MANUAL', 9001, '2026-12', 'PENDING_REVIEW', 9003),
                       (9203, 'REFUSED', 9001, '2026-12', 'REJECTED', NULL),
                       (9204, 'STOPPED', 9001, '2026-12', 'CLOSED', NULL),
                       (9205, 'UNLINKED', 9001, '2026-12', 'PENDING_REVIEW', NULL)
                """);
        jdbc.update("""
                INSERT INTO supply_stock_plan_item (id, plan_id, sku_id, requested_qty)
                SELECT id, id, 8101, 7 FROM supply_stock_plan WHERE id BETWEEN 9201 AND 9205
                """);
        jdbc.update("""
                INSERT INTO supply_fulfillment_line (id, task_id, item_kind, source_line_id, sku_id, sku_code,
                                                     product_name, quantity, urgent_plan_id)
                SELECT id, 9101, 'SALE', id, 8101, 'TEST', '测试商品', 7, id
                FROM supply_stock_plan WHERE id IN (9201, 9203, 9204)
                """);
        var upgrade = Flyway.configure().dataSource(source).target("202612291400").load();
        assertThat(upgrade.migrate().migrationsExecuted).isOne();
        assertThat(upgrade.migrate().migrationsExecuted).isZero();
        assertThat(jdbc.queryForList("""
                SELECT CONCAT(p.status, '/', p.version, '/', i.approved_qty)
                FROM supply_stock_plan p JOIN supply_stock_plan_item i ON i.plan_id = p.id
                WHERE p.id BETWEEN 9201 AND 9205 ORDER BY p.id
                """, String.class)).containsExactly("APPROVED/2/7", "PENDING_REVIEW/1/0",
                "REJECTED/1/0", "CLOSED/1/0", "PENDING_REVIEW/1/0");
    }

    private void verifyCustomerAcceptancePermission(DriverManagerDataSource source, JdbcTemplate jdbc) {
        var upgrade = Flyway.configure().dataSource(source).target("202612161708").load();
        // 模拟已授权出库的仓管角色，保留其原授权，拒绝让悬空授权意外获得客户签收能力。
        jdbc.update("""
                INSERT INTO iam_role_grant (role_id, permission_id, data_scope)
                VALUES (4, 2117, 'UNIT'), (4, 2118, 'ALL')
                """);
        assertThatThrownBy(upgrade::migrate).hasStackTraceContaining("1242");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM iam_permission WHERE id = 2118",
                Integer.class)).isZero();

        // 仅在测试容器清除本例构造的悬空授权，重新验证升级和重复执行。
        jdbc.update("DELETE FROM iam_role_grant WHERE role_id = 4 AND permission_id = 2118");
        upgrade.repair();
        assertThat(upgrade.migrate().migrationsExecuted).isOne();
        assertThat(upgrade.migrate().migrationsExecuted).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM iam_permission
                WHERE id = 2118 AND code = 'warehouseDetail.accept' AND parent_id = 1010
                  AND scope_kind = 'ASSIGNED' AND deleted = 0
                """, Integer.class)).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM iam_role_grant WHERE permission_id = 2118",
                Integer.class)).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT data_scope FROM iam_role_grant WHERE role_id = 4 AND permission_id = 2117
                """, String.class)).isEqualTo("UNIT");
    }
}
