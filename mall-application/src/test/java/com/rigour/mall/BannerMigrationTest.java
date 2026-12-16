package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

@Testcontainers
class BannerMigrationTest {
    @Container
    static final MySQLContainer mysql = new MySQLContainer("mysql:8.4.13.1");

    @Test
    void preservesLegacyDataAndRejectsCompetingSettingsBeforeDdl() {
        var source = new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
        Flyway.configure().dataSource(source).target("202612161050").load().migrate();
        var jdbc = new JdbcTemplate(source);
        jdbc.update("""
                INSERT INTO operations_banner (id,title,image_key,target_type,target_id,target_url,start_at)
                VALUES (98,'旧活动','old-key','NOTICE',9,'legacy',CURRENT_TIMESTAMP(6))
                """);
        jdbc.update("""
                INSERT INTO operations_home_setting (id,banner_interval_sec,hot_recommend_mode,default_sales_threshold)
                VALUES (77,3,'MANUAL',62),(78,5,'AUTO',10)
                """);
        var upgrade = Flyway.configure().dataSource(source).target("202612161101").load();
        assertThatThrownBy(upgrade::migrate).hasStackTraceContaining("1242");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns
                WHERE table_schema = DATABASE() AND table_name = 'operations_banner' AND column_name = 'image_file_id'
                """, Integer.class)).isZero();
        // 仅在本测试容器里模拟人工确认冲突的结果。
        jdbc.update("UPDATE operations_home_setting SET deleted=1 WHERE id=78");
        upgrade.repair();
        // 没有外键时也不能让历史悬空授权在新增动作后自动生效。
        jdbc.update("INSERT INTO iam_role_grant(role_id,permission_id,data_scope) VALUES(3,2251,'ALL')");
        assertThatThrownBy(upgrade::migrate).hasStackTraceContaining("1242");
        jdbc.update("DELETE FROM iam_role_grant WHERE role_id=3 AND permission_id=2251");
        upgrade.repair();
        assertThat(upgrade.migrate().migrationsExecuted).isPositive();
        assertThat(upgrade.migrate().migrationsExecuted).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT CONCAT(id,':',banner_interval_sec,':',hot_recommend_mode,':',default_sales_threshold)
                FROM operations_home_setting WHERE deleted=0
                """, String.class)).isEqualTo("77:3:MANUAL:62");
        assertThatThrownBy(() -> jdbc.update("INSERT INTO operations_home_setting(id) VALUES(99)"))
                .isInstanceOf(DuplicateKeyException.class);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM operations_banner
                WHERE id=98 AND target_id=9 AND target_url='legacy' AND image_key='old-key' AND enabled=1
                  AND first_enabled_at IS NULL AND content IS NULL AND image_file_id IS NULL AND category_code IS NULL
                """, Integer.class)).isOne();
        assertThat(jdbc.queryForList("""
                SELECT DISTINCT r.code FROM iam_role r JOIN iam_role_grant g ON g.role_id=r.id
                JOIN iam_permission p ON p.id=g.permission_id WHERE p.code LIKE 'banners.%'
                """, String.class)).containsExactly("OPERATIONS");

        var dictionaries = Flyway.configure().dataSource(source).target("202612161102").load();
        jdbc.update("""
                INSERT INTO sys_dict_item(id,dict_type_id,dict_code,item_code,item_label)
                VALUES(98765,312,'operations_banner_target_type','CUSTOM','已有项')
                """);
        assertThatThrownBy(dictionaries::migrate).hasStackTraceContaining("1242");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys_dict_type WHERE id IN (310,311,312)",
                Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT item_label FROM sys_dict_item WHERE id=98765",
                String.class)).isEqualTo("已有项");
        jdbc.update("DELETE FROM sys_dict_item WHERE id=98765");
        dictionaries.repair();
        assertThat(dictionaries.migrate().migrationsExecuted).isOne();
        assertThat(dictionaries.migrate().migrationsExecuted).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys_dict_item WHERE dict_type_id IN (310,311,312)",
                Integer.class)).isEqualTo(12);
    }
}
