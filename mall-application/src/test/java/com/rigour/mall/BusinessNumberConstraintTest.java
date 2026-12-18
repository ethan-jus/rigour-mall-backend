package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.SQLException;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

/** 从仍允许自定义编号的版本升级，验证旧单可以继续履约，新写入不能绕过业务编号生成规则。 */
@Testcontainers
class BusinessNumberConstraintTest {
    @Container static final MySQLContainer mysql = new MySQLContainer("mysql:8.4.13.1");

    private static final String RECEIVABLE = """
            INSERT INTO finance_receivable (id, receivable_no, order_no, receivable_amount)
            VALUES (?, ?, ?, 100)
            """;
    private static final String DISCOUNT = """
            INSERT INTO catalog_cash_discount_rule (id, rule_code, name, discount_rate, valid_from)
            VALUES (?, ?, '现金活动', 0.95, '2026-01-01')
            """;
    private static final String TERM = """
            INSERT INTO credit_payment_term_option (id, term_code, term_name, credit_days, contract_template_code)
            VALUES (?, ?, '七天账期', 7, ?)
            """;

    @Test
    void upgradePreservesOriginalNumbersAndChecksNewWrites() {
        var source = new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
        Flyway.configure().dataSource(source).target("202612181900").load().migrate();
        var jdbc = new JdbcTemplate(source);
        jdbc.update(RECEIVABLE, 701, "AR700", "DD700");
        jdbc.update(DISCOUNT, 702, "WINTER");
        jdbc.update(TERM, 703, "OLD7", "CT-OLD7");
        jdbc.update(TERM, 704, "OLD-NO-TEMPLATE", null);

        Flyway.configure().dataSource(source).load().migrate();
        verifyLegacyUpdates(jdbc);
        verifyGeneratedNumbers(jdbc);
        verifyListingsAndGifts(jdbc);
        verifyContractsAndInvoices(jdbc);
    }

    private static void verifyLegacyUpdates(JdbcTemplate jdbc) {
        assertThat(jdbc.update("""
                UPDATE finance_receivable SET received_amount = 100, status = 'PAID'
                WHERE id = 701 AND receivable_no = 'AR700' AND order_no = 'DD700'
                """)).isOne();
        assertThat(jdbc.update("""
                UPDATE catalog_cash_discount_rule SET name = '现金折扣'
                WHERE id = 702 AND rule_code = 'WINTER'
                """)).isOne();
        assertThat(jdbc.update("""
                UPDATE credit_payment_term_option SET version = version + 1
                WHERE (id = 703 AND term_code = 'OLD7' AND contract_template_code = 'CT-OLD7')
                   OR (id = 704 AND term_code = 'OLD-NO-TEMPLATE' AND contract_template_code IS NULL)
                   OR (term_code = 'CASH' AND contract_template_code IS NULL)
                """)).isEqualTo(3);
        rejects(jdbc, "UPDATE finance_receivable SET receivable_no = 'AR799' WHERE id = 701");
        rejects(jdbc, "UPDATE catalog_cash_discount_rule SET rule_code = 'winter' WHERE id = 702");
        rejects(jdbc, "UPDATE credit_payment_term_option SET contract_template_code = NULL WHERE id = 703");
        rejects(jdbc, "UPDATE credit_payment_term_option SET term_code = 'OTHER' WHERE id = 704");
    }

    private static void verifyGeneratedNumbers(JdbcTemplate jdbc) {
        rejects(jdbc, RECEIVABLE, 711, "AR710", "DD710");
        assertThat(jdbc.update(RECEIVABLE, 711, "AR711", "DD710")).isOne();
        rejects(jdbc, DISCOUNT, 712, "CUSTOM");
        rejects(jdbc, DISCOUNT, 712, "cd712");
        assertThat(jdbc.update(DISCOUNT, 712, "CD712")).isOne();
        rejects(jdbc, TERM, 713, "TERM713", null);
        rejects(jdbc, TERM, 713, "TERM713", "CT-TERM-714");
        rejects(jdbc, TERM, 713, "TERM0713", "CT-TERM-713");
        assertThat(jdbc.update(TERM, 713, "TERM713", "CT-TERM-713")).isOne();

        var receipt = """
                INSERT INTO finance_receipt (id, receipt_no, pay_channel, amount, unallocated_amount, received_at)
                VALUES (714, ?, 'BANK_TRANSFER', 100, 0, UTC_TIMESTAMP(6))
                """;
        rejects(jdbc, receipt, "RCPT715");
        assertThat(jdbc.update(receipt, "RCPT714")).isOne();
        var payment = """
                INSERT INTO finance_supplier_payment
                    (id, payment_no, payable_no, supplier_code, amount, operator_id, paid_at)
                VALUES (715, ?, 'AP720', 'TEST-SUP', 100, 1, UTC_TIMESTAMP(6))
                """;
        rejects(jdbc, payment, "PMT715 ");
        assertThat(jdbc.update(payment, "PMT715")).isOne();
    }

    private static void verifyListingsAndGifts(JdbcTemplate jdbc) {
        var listing = """
                INSERT INTO catalog_listing
                    (id, sale_product_no, product_code, sku_code, display_title, sale_price, description)
                VALUES (721, ?, 'TEST-PRODUCT', 'TEST-SKU', '测试商品', 10, '标准规格')
                """;
        rejects(jdbc, listing, "SAL-0000000000721");
        rejects(jdbc, listing, "SAL-1700000000721\n");
        assertThat(jdbc.update(listing, "SAL-1700000000721")).isOne();
        var promotion = """
                INSERT INTO catalog_promo_gift_rule (id, rule_no, rule_type, rule_name, min_order_amount)
                VALUES (?, ?, ?, '测试买赠', 10)
                """;
        rejects(jdbc, promotion, 722, "PR-000", "PRODUCT_GIFT");
        rejects(jdbc, promotion, 722, "PR-0001", "PRODUCT_GIFT");
        rejects(jdbc, promotion, 722, "PR-DEFAULT-MINI_PROGRAM", "PRODUCT_GIFT");
        assertThat(jdbc.update(promotion, 722, "PR-001", "PRODUCT_GIFT")).isOne();
        assertThat(jdbc.update(promotion, 723, "PR-1000", "PRODUCT_GIFT")).isOne();
        assertThat(jdbc.update(promotion, 724, "PR-DEFAULT-MINI_PROGRAM", "DEFAULT_GIFT")).isOne();
    }

    private static void verifyContractsAndInvoices(JdbcTemplate jdbc) {
        var contract = """
                INSERT INTO contract_order_agreement (id, contract_no, order_no, club_code, template_code,
                    template_version_no, contract_amount, credit_days, due_date)
                VALUES (731, ?, ?, 'TEST-CLUB', 'CT-TERM-713', 1, 100, 7, '2026-12-25')
                """;
        rejects(jdbc, contract, "HT731", "DD730");
        rejects(jdbc, contract, "HT0730", "DD0730");
        assertThat(jdbc.update(contract, "HT730", "DD730")).isOne();

        var request = """
                INSERT INTO finance_invoice_request (id, request_no, user_no, invoice_type, title, total_amount)
                VALUES (732, ?, 'TEST-BUYER', 'VAT_NORMAL', '个人', 100)
                """;
        rejects(jdbc, request, "KP0");
        rejects(jdbc, request, "KP9223372036854775808");
        assertThat(jdbc.update(request, "KP9223372036854775807")).isOne();
        var issued = """
                INSERT INTO finance_invoice_document (id, request_no, invoice_no, amount, issued_at)
                VALUES (733, 'KP9223372036854775807', ?, 100, UTC_TIMESTAMP(6))
                """;
        rejects(jdbc, issued, "FP01");
        assertThat(jdbc.update(issued, "FP734")).isOne();
        var received = """
                INSERT INTO finance_supplier_invoice (id, payable_no, supplier_code, invoice_no, invoice_amount, file_ref)
                VALUES (735, 'AP720', 'TEST-SUP', ?, 100, JSON_OBJECT('file_key', 'test/invoice.pdf', 'url', ''))
                """;
        rejects(jdbc, received, "fp736");
        assertThat(jdbc.update(received, "FP736")).isOne();
    }

    /** 只接受 MySQL CHECK 拒绝，避免唯一键冲突或缺失必填列造成误判。 */
    private static void rejects(JdbcTemplate jdbc, String sql, Object... args) {
        assertThatThrownBy(() -> jdbc.update(sql, args)).as(sql)
                .isInstanceOfSatisfying(DataAccessException.class, error ->
                        assertThat(error.getMostSpecificCause()).isInstanceOfSatisfying(SQLException.class,
                                cause -> assertThat(cause.getErrorCode()).isEqualTo(3819)));
    }
}
