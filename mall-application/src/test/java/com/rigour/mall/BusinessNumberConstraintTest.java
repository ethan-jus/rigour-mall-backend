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
    private static final String LEGACY_DISCOUNT = """
            INSERT INTO catalog_cash_discount_rule (id, rule_code, name, discount_rate, valid_from)
            VALUES (?, ?, '现金活动', 0.95, '2026-01-01')
            """;
    private static final String SALES_RULE = """
            INSERT INTO catalog_cash_discount_rule (id, rule_code, name, min_order_amount,
                sales_min_rate_bps, sales_max_rate_bps, valid_from, valid_to)
            VALUES (?, ?, '销售授权', 100, 7000, 8000, '2026-01-01', '2099-01-01')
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
        jdbc.update(LEGACY_DISCOUNT, 702, "WINTER");
        jdbc.update(TERM, 703, "OLD7", "CT-OLD7");
        jdbc.update(TERM, 704, "OLD-NO-TEMPLATE", null);
        jdbc.update("""
                INSERT INTO trade_club_order_verification
                    (id,club_code,target_phone,challenge_no,code_hash,expires_at,buyer_no,checkout_token_hash)
                VALUES (710,'TEST-CLUB','13800000001','OLD-CHALLENGE','TEST',UTC_TIMESTAMP(6),'TEST-BUYER',REPEAT('b',64))
                """);
        jdbc.update("""
                INSERT INTO catalog_listing
                    (id, sale_product_no, product_code, sku_code, display_title, sale_price, description, deleted)
                VALUES (705, 'SAL-1700000000705', 'OLD-PRODUCT', 'OLD-SKU', '旧款', 15, '历史规格', 1)
                """);
        jdbc.update("""
                INSERT INTO catalog_promo_gift_rule (id, rule_no, rule_type, rule_name, min_order_amount)
                VALUES (706, 'PR-001', 'PRODUCT_GIFT', '历史买赠', 20)
                """);
        jdbc.update("""
                INSERT INTO finance_receipt (id, receipt_no, pay_channel, amount, unallocated_amount, received_at)
                VALUES (707, 'RCPT707', 'WECHAT', 100, 0, UTC_TIMESTAMP(6))
                """);
        jdbc.update("""
                INSERT INTO finance_supplier_payment
                    (id, payment_no, payable_no, supplier_code, amount, operator_id, paid_at)
                VALUES (708, 'PMT708', 'AP720', 'TEST-SUP', 100, 1, UTC_TIMESTAMP(6))
                """);
        jdbc.update("""
                INSERT INTO contract_template_profile (id, template_code, title, created_by)
                VALUES (709, 'CT-OLD7', '历史合同', 1)
                """);

        Flyway.configure().dataSource(source).load().migrate();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.statistics
                WHERE table_schema=DATABASE() AND seq_in_index=1 AND non_unique=1
                  AND ((table_name='trade_order_item' AND index_name='idx_order_item_listing_no' AND column_name='sale_product_no')
                    OR (table_name='trade_order_gift' AND index_name='idx_order_gift_rule_no' AND column_name='rule_no'))
                """, Integer.class)).isEqualTo(2);
        verifyLegacyUpdates(jdbc);
        verifyCreditAndChallenge(jdbc);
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
                WHERE id = 702 AND rule_code = 'WINTER' AND discount_rate = 0.95
                """)).isOne();
        assertThat(jdbc.update("""
                UPDATE credit_payment_term_option SET version = version + 1
                WHERE (id = 703 AND term_code = 'OLD7' AND contract_template_code = 'CT-OLD7')
                   OR (id = 704 AND term_code = 'OLD-NO-TEMPLATE' AND contract_template_code IS NULL)
                   OR (term_code = 'CASH' AND contract_template_code IS NULL)
                """)).isEqualTo(3);
        for (var table : new String[] {"catalog_listing", "catalog_promo_gift_rule", "finance_receipt",
                "finance_supplier_payment", "contract_template_profile"}) {
            assertThat(jdbc.update("UPDATE " + table + " SET version=version+1 WHERE id BETWEEN 705 AND 709")).isOne();
        }
        assertThat(jdbc.update("UPDATE trade_club_order_verification SET order_no='DD700' WHERE id=710")).isOne();
        rejects(jdbc, "UPDATE trade_club_order_verification SET challenge_no=REPEAT('c',32) WHERE id=710");
        rejects(jdbc, "UPDATE catalog_listing SET sale_product_no='ZS705' WHERE id=705");
        rejects(jdbc, "UPDATE catalog_promo_gift_rule SET rule_no='MZ706' WHERE id=706");
        rejects(jdbc, "UPDATE finance_receipt SET receipt_no='SK707',bank_serial_no='NEW' WHERE id=707");
        rejects(jdbc, "UPDATE finance_supplier_payment SET payment_no='FK708',bank_serial_no='NEW' WHERE id=708");
        rejects(jdbc, "UPDATE contract_template_profile SET template_code='MB703' WHERE id=709");
        rejects(jdbc, "UPDATE finance_receivable SET receivable_no = 'AR701' WHERE id = 701");
        rejects(jdbc, "UPDATE finance_receivable SET receivable_no = 'AR799' WHERE id = 701");
        rejects(jdbc, "UPDATE catalog_cash_discount_rule SET rule_code = 'winter' WHERE id = 702");
        rejects(jdbc, "UPDATE credit_payment_term_option SET contract_template_code = NULL WHERE id = 703");
        rejects(jdbc, "UPDATE credit_payment_term_option SET term_code = 'OTHER' WHERE id = 704");
    }

    private static void verifySalesRules(JdbcTemplate jdbc) {
        rejects(jdbc, SALES_RULE, 712, "CUSTOM");
        rejects(jdbc, SALES_RULE, 712, "cd712");
        rejects(jdbc, LEGACY_DISCOUNT, 712, "CD712");
        assertThat(jdbc.update(SALES_RULE, 712, "CD712")).isOne();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM catalog_cash_discount_rule
                WHERE id=712 AND discount_rate=1 AND enabled=0
                """, Integer.class)).isOne();
        for (String assignment : new String[] {
                "discount_rate=0.8", "sales_min_rate_bps=NULL", "sales_max_rate_bps=NULL",
                "sales_min_rate_bps=NULL, sales_max_rate_bps=NULL", "sales_min_rate_bps=900",
                "sales_max_rate_bps=10100", "sales_min_rate_bps=7050", "sales_max_rate_bps=8050",
                "sales_min_rate_bps=8100", "min_order_amount=0", "valid_to=NULL", "valid_to=valid_from"
        }) {
            rejects(jdbc, "UPDATE catalog_cash_discount_rule SET " + assignment + " WHERE id=712");
        }
        assertThat(jdbc.update("""
                UPDATE catalog_cash_discount_rule SET sales_min_rate_bps=1000, sales_max_rate_bps=10000 WHERE id=712
                """)).isOne();
    }

    private static void verifyGeneratedNumbers(JdbcTemplate jdbc) {
        rejects(jdbc, RECEIVABLE, 711, "AR711", "DD00711");
        rejects(jdbc, RECEIVABLE, 711, "AR710", "DD710");
        assertThat(jdbc.update(RECEIVABLE, 711, "AR711", "DD710")).isOne();
        verifySalesRules(jdbc);
        rejects(jdbc, TERM, 713, "TERM713", "CT-TERM-713");
        rejects(jdbc, TERM, 713, "ZQ713", null);
        rejects(jdbc, TERM, 713, "ZQ713", "MB714");
        rejects(jdbc, TERM, 713, "ZQ0713", "MB713");
        assertThat(jdbc.update(TERM, 713, "ZQ713", "MB713")).isOne();

        var receipt = """
                INSERT INTO finance_receipt (id, receipt_no, pay_channel, bank_serial_no, amount, unallocated_amount, received_at)
                VALUES (714, ?, 'BANK_TRANSFER', ?, 100, 0, UTC_TIMESTAMP(6))
                """;
        rejects(jdbc, receipt, "RCPT714", "00071");
        rejects(jdbc, receipt, "SK715", "00071");
        var payable = """
                INSERT INTO finance_supplier_payable (id,payable_no,supplier_code,payable_amount)
                VALUES (720, ?, 'TEST-SUP', 100)
                """;
        rejects(jdbc, payable, "AP719");
        assertThat(jdbc.update(payable, "AP720")).isOne();
        var payment = """
                INSERT INTO finance_supplier_payment
                    (id, payment_no, payable_no, supplier_code, amount, operator_id, paid_at, bank_serial_no)
                VALUES (715, ?, 'AP720', 'TEST-SUP', 100, 1, UTC_TIMESTAMP(6), ?)
                """;
        rejects(jdbc, payment, "PMT715", "00072");
        rejects(jdbc, payment, "FK715 ", "00072");
        for (String bad : new String[] {null, "", " ", "A B", "A\nB", "A\0B", "A\u00A0B"}) {
            rejects(jdbc, receipt, "SK714", bad);
            rejects(jdbc, payment, "FK715", bad);
        }
        assertThat(jdbc.update(receipt, "SK714", "00071")).isOne();
        assertThat(jdbc.update(payment, "FK715", "00072")).isOne();
    }

    private static void verifyCreditAndChallenge(JdbcTemplate jdbc) {
        var profile = """
                INSERT INTO contract_template_profile (id, template_code, title, created_by)
                VALUES (741, ?, '测试合同', 1)
                """;
        rejects(jdbc, profile, "CT-TERM-713");
        rejects(jdbc, profile, "MB0713");
        assertThat(jdbc.update(profile, "MB713")).isOne();
        var movement = """
                INSERT INTO credit_movement(id,account_id,order_no,biz_type,biz_no,delta_amount,after_used_amount)
                VALUES (?, 1, ?, ?, ?, 100, 100)
                """;
        rejects(jdbc, movement, 742, "DD700", "RESERVE", "DD701");
        rejects(jdbc, movement, 742, "BAD", "RESERVE", "BAD");
        rejects(jdbc, movement, 743, "DD700", "REPAY", "AR001");
        assertThat(jdbc.update(movement, 742, "DD700", "RESERVE", "DD700")).isOne();
        assertThat(jdbc.update(movement, 743, "DD700", "REPAY", "AR700")).isOne();
        var challenge = """
                INSERT INTO trade_club_order_verification
                    (id,club_code,target_phone,challenge_no,code_hash,expires_at,buyer_no,checkout_token_hash)
                VALUES (744,'TEST-CLUB','13800000000',?,'TEST',UTC_TIMESTAMP(6),'TEST-BUYER',REPEAT('a',64))
                """;
        rejects(jdbc, challenge, "QA-CREDIT-CHALLENGE");
        rejects(jdbc, challenge, "Z".repeat(32));
        assertThat(jdbc.update(challenge, "a".repeat(32))).isOne();
        rejects(jdbc, "UPDATE trade_club_order_verification SET order_no='DD00700' WHERE id=744");
    }

    private static void verifyListingsAndGifts(JdbcTemplate jdbc) {
        var listing = """
                INSERT INTO catalog_listing
                    (id, sale_product_no, product_code, sku_code, display_title, sale_price, description)
                VALUES (721, ?, 'TEST-PRODUCT', 'TEST-SKU', '测试商品', 10, '标准规格')
                """;
        rejects(jdbc, listing, "SAL-0000000000721");
        rejects(jdbc, listing, "SAL-1700000000721\n");
        rejects(jdbc, listing, "SAL-1700000000721");
        rejects(jdbc, listing, "ZS720");
        rejects(jdbc, listing, "ZS0721");
        assertThat(jdbc.update(listing, "ZS721")).isOne();
        var promotion = """
                INSERT INTO catalog_promo_gift_rule (id, rule_no, rule_type, rule_name, min_order_amount)
                VALUES (?, ?, ?, '测试买赠', 10)
                """;
        rejects(jdbc, promotion, 722, "PR-000", "PRODUCT_GIFT");
        rejects(jdbc, promotion, 722, "PR-0001", "PRODUCT_GIFT");
        rejects(jdbc, promotion, 722, "PR-DEFAULT-MINI_PROGRAM", "PRODUCT_GIFT");
        rejects(jdbc, promotion, 722, "PR-002", "PRODUCT_GIFT");
        rejects(jdbc, promotion, 722, "MZ723", "PRODUCT_GIFT");
        assertThat(jdbc.update(promotion, 722, "MZ722", "PRODUCT_GIFT")).isOne();
        assertThat(jdbc.update(promotion, 723, "MZ723", "PRODUCT_GIFT")).isOne();
        assertThat(jdbc.update(promotion, 724, "PR-DEFAULT-MINI_PROGRAM", "DEFAULT_GIFT")).isOne();
    }

    private static void verifyContractsAndInvoices(JdbcTemplate jdbc) {
        var contract = """
                INSERT INTO contract_order_agreement (id, contract_no, order_no, club_code, template_code,
                    template_version_no, contract_amount, credit_days, due_date)
                VALUES (731, ?, ?, 'TEST-CLUB', 'MB713', 1, 100, 7, '2026-12-25')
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
