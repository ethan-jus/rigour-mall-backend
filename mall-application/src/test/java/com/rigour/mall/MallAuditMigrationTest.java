package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

/** 验证存量商城数据库统一公共审计字段时保留真实历史。 */
@Testcontainers
class MallAuditMigrationTest {
    @Container static final MySQLContainer mysql = new MySQLContainer("mysql:8.4.13.1");

    @Test
    void upgradesExistingAuditValuesAndCompletesAllBusinessTables() {
        var source = new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
        Flyway.configure().dataSource(source).target("202612151560").load().migrate();
        var jdbc = new JdbcTemplate(source);
        jdbc.update("""
                UPDATE catalog_business_sequence
                SET revision=9, created_time='2025-01-01 00:00:00.111111', updated_time='2025-01-01 00:00:00.222222'
                WHERE sequence_code='LISTING'
                """);
        jdbc.update("""
                INSERT INTO iam_audit (id,actor_name,roles_snapshot,area,action_name,target,result,client_ip,occurred_at)
                VALUES (99160001,'测试人员','测试角色','TEST','校验','数据库审计','SUCCESS','192.0.2.1','2025-01-01 00:00:00.333333')
                """);
        jdbc.update("INSERT INTO iam_audit_unit (audit_id,unit_id) VALUES (99160001,99160002)");
        jdbc.update("""
                INSERT INTO supply_stock_plan_review (id,plan_id,reviewer_id,decision,revision,reviewed_at)
                VALUES (99160003,99160004,99160005,'APPROVED',6,'2025-01-01 00:00:00.444444')
                """);

        var upgrade = Flyway.configure().dataSource(source).target("202612151600").load();
        assertThat(upgrade.migrate().migrationsExecuted).isOne();
        assertThat(upgrade.migrate().migrationsExecuted).isZero();

        assertThat(jdbc.queryForList("""
                SELECT t.table_name FROM information_schema.tables t
                LEFT JOIN information_schema.columns c ON c.table_schema=t.table_schema AND c.table_name=t.table_name
                  AND c.column_name IN ('version','created_by','created_at','updated_by','updated_at','deleted')
                WHERE t.table_schema=DATABASE() AND t.table_type='BASE TABLE' AND t.table_name<>'flyway_schema_history'
                GROUP BY t.table_name HAVING COUNT(c.column_name)<>6
                """, String.class)).isEmpty();
        assertThat(jdbc.queryForList("""
                SELECT CONCAT(table_name,'.',column_name) FROM information_schema.columns
                WHERE table_schema=DATABASE() AND table_name<>'flyway_schema_history'
                  AND NOT REGEXP_LIKE(column_comment,'[一-龥]')
                """, String.class)).isEmpty();
        assertThat(jdbc.queryForList("""
                SELECT table_name FROM information_schema.tables
                WHERE table_schema=DATABASE() AND table_name<>'flyway_schema_history' AND table_type='BASE TABLE'
                  AND NOT REGEXP_LIKE(table_comment,'[一-龥]')
                """, String.class)).isEmpty();
        assertThat(jdbc.queryForObject("""
                SELECT CONCAT(version,':',MICROSECOND(created_at),':',MICROSECOND(updated_at))
                FROM catalog_business_sequence WHERE sequence_code='LISTING'
                """, String.class)).isEqualTo("9:111111:222222");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM iam_audit WHERE id=99160001 AND created_at=occurred_at AND updated_at=occurred_at
                  AND version=1 AND deleted=0 AND created_by IS NULL AND updated_by IS NULL
                """, Integer.class)).isOne();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM iam_audit_unit WHERE audit_id=99160001 AND created_at IS NULL AND updated_at IS NULL
                """, Integer.class)).isOne();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM supply_stock_plan_review WHERE id=99160003 AND version=1 AND revision=6
                  AND created_at=reviewed_at AND updated_at=reviewed_at
                """, Integer.class)).isOne();
        jdbc.update("INSERT INTO iam_audit_unit (audit_id,unit_id) VALUES (99160001,99160006)");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM iam_audit_unit WHERE unit_id=99160006 AND created_at IS NOT NULL AND updated_at=created_at
                  AND version=1 AND deleted=0
                """, Integer.class)).isOne();
    }
}
