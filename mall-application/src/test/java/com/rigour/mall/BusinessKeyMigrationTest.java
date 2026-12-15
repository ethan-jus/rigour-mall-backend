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

/** 验证从双字段历史数据升级后，同一报价序号不会串单，财务应收仍指向成交订单。 */
@Testcontainers
class BusinessKeyMigrationTest {
    @Container static final MySQLContainer mysql = new MySQLContainer("mysql:8.4.13.1");

    @Test
    void upgradeResolvesMissingNumbersAndKeepsSingleBusinessReference() {
        var source = new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
        Flyway.configure().dataSource(source).target("202612151920").load().migrate();
        var jdbc = new JdbcTemplate(source);
        jdbc.update("INSERT INTO identity_user (id, user_no) VALUES (611, 'QA-MEMBER-611')");
        jdbc.update("""
                INSERT INTO trade_order
                    (id, order_no, order_type, pay_mode, user_id, goods_amount, payable_amount,
                     status, current_price_version_id, version, updated_at)
                VALUES (621, 'DD253650447837589501', 'PERSONAL', 'CASH', 611, 169, 169,
                        'PENDING_PAY', 631, 3, '2026-12-15 01:00:00'),
                       (622, 'DD253650447837589502', 'PERSONAL', 'CASH', 611, 389, 389,
                        'PENDING_PAY', 632, 4, '2026-12-15 02:00:00')
                """);
        jdbc.update("""
                INSERT INTO trade_order_price_version
                    (id, order_id, version_no, source_type, original_amount, adjusted_amount)
                VALUES (631, 621, 1, 'SYSTEM_QUOTE', 169, 169), (632, 622, 1, 'SYSTEM_QUOTE', 389, 389)
                """);
        jdbc.update("""
                INSERT INTO finance_receivable (id, receivable_no, order_id, receivable_amount)
                VALUES (641, 'QA-AR-641', 622, 389)
                """);
        // 鹰眼续约与商城单可能使用相同的内部 ID，模拟旧版按 ID 错填商城号。
        jdbc.update("""
                INSERT INTO hawk_renewal_order (id,renewal_no,device_id,club_id,user_id,renew_months,payable_amount)
                VALUES (621,'QA-RENEW-621',701,702,611,12,200)
                """);
        jdbc.update("""
                INSERT INTO finance_payment_txn (id,txn_no,biz_type,order_id,order_no,channel,amount)
                VALUES (691,'QA-TXN-691','HAWK_RENEWAL',621,'DD253650447837589501','WECHAT',200),
                       (692,'QA-TXN-692','SALES_ORDER',621,NULL,'WECHAT',169)
                """);
        jdbc.update("""
                INSERT INTO finance_refund_txn (id,refund_no,payment_txn_id,order_id,order_no,channel,refund_amount)
                VALUES (693,'QA-REFUND-693',691,621,'DD253650447837589501','WECHAT',200),
                       (694,'QA-REFUND-694',692,621,NULL,'WECHAT',169)
                """);
        var upgrade = Flyway.configure().dataSource(source).target("202612152000").load();
        assertThat(upgrade.migrate().migrationsExecuted).isOne();
        assertThat(upgrade.migrate().migrationsExecuted).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE()
                AND ((table_name = 'trade_order' AND column_name IN
                     ('user_id','club_id','policy_version_id','current_price_version_id'))
                  OR (table_name IN ('trade_order_price_version','finance_receivable') AND column_name = 'order_id')
                  OR (table_name = 'catalog_listing' AND column_name IN ('sku_id','spu_id')))
                """, Integer.class)).isZero();
        assertThat(jdbc.queryForList("""
                SELECT p.id FROM trade_order o JOIN trade_order_price_version p
                  ON p.order_no = o.order_no AND p.version_no = o.current_price_version_no
                JOIN finance_receivable f ON f.order_no = o.order_no
                WHERE o.user_no = 'QA-MEMBER-611' AND o.club_code IS NULL AND f.receivable_no = 'QA-AR-641'
                  AND o.version = 4 AND o.updated_at = '2026-12-15 02:00:00' AND p.adjusted_amount = f.receivable_amount
                """, Long.class)).containsExactly(632L);
        assertThat(jdbc.queryForList("""
                SELECT f.order_no FROM finance_refund_txn f JOIN finance_payment_txn p
                  ON p.txn_no = f.payment_txn_no AND p.order_no = f.order_no ORDER BY f.id
                """, String.class)).containsExactly("QA-RENEW-621", "DD253650447837589501");
        verifyUniqueNumbers(jdbc);
    }

    /** 更换主键和关联对象也不能复用单号，逻辑删除后仍保留编号。 */
    private void verifyUniqueNumbers(JdbcTemplate jdbc) {
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO trade_order (id, order_no, order_type, pay_mode, user_no, goods_amount, payable_amount, status)
                VALUES (623,'DD253650447837589502','PERSONAL','CASH','QA-MEMBER-611',389,389,'PENDING_PAY')
                """)).isInstanceOf(DuplicateKeyException.class).hasMessageContaining("uk_trade_order_order_no");
        String listing = """
                INSERT INTO catalog_listing (id,sale_product_no,product_code,sku_code,display_title,sale_price,description,deleted)
                VALUES (?, 'SAL-1797318959499','QA-CHALK',?, '台球巧粉',10,'蓝色',?)
                """;
        jdbc.update(listing, 651, "QA-CHALK-A", 1);
        assertThatThrownBy(() -> jdbc.update(listing, 652, "QA-CHALK-B", 0))
                .isInstanceOf(DuplicateKeyException.class).hasMessageContaining("uk_listing_sale_product_no");
        String request = """
                INSERT INTO finance_invoice_request (id,request_no,user_no,invoice_type,title,total_amount)
                VALUES (?, 'QA-REQ-661','QA-MEMBER-611','VAT_NORMAL','个人',389)
                """;
        jdbc.update(request, 661);
        assertThatThrownBy(() -> jdbc.update(request, 662))
                .isInstanceOf(DuplicateKeyException.class).hasMessageContaining("uk_finance_invoice_request_request_no");
        String issued = """
                INSERT INTO finance_invoice_document (id,request_no,invoice_no,amount,issued_at)
                VALUES (?, 'QA-REQ-661','26112000000000000671',389,NOW())
                """;
        jdbc.update(issued, 671);
        assertThatThrownBy(() -> jdbc.update(issued, 672))
                .isInstanceOf(DuplicateKeyException.class).hasMessageContaining("uk_finance_invoice_document_invoice_no");
        String received = """
                INSERT INTO finance_supplier_invoice (id,payable_no,supplier_code,invoice_no,invoice_amount,file_ref)
                VALUES (?,?,?,?,100,JSON_OBJECT('file_key','finance/qa.pdf','url',''))
                """;
        jdbc.update(received, 681, "QA-AP-681", "QA-SUP-1", "26112000000000000681");
        assertThatThrownBy(() -> jdbc.update(received, 682, "QA-AP-682", "QA-SUP-2", "26112000000000000681"))
                .isInstanceOf(DuplicateKeyException.class).hasMessageContaining("uk_finance_supplier_invoice_invoice_no");
        assertThatThrownBy(() -> jdbc.update(received, 683, "QA-AP-683", "QA-SUP-2", "26112000000000000681 "))
                .hasMessageContaining("chk_supplier_invoice_number");
    }
}
