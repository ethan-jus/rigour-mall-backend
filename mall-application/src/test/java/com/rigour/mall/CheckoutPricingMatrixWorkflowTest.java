package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.usecase.trade.checkout.CartView;
import com.rigour.mall.usecase.trade.checkout.CheckoutSource;
import com.rigour.mall.usecase.trade.checkout.MiniCart;
import com.rigour.mall.usecase.trade.checkout.MiniCheckout;
import com.rigour.mall.usecase.trade.checkout.OrderIntention;
import com.rigour.mall.usecase.trade.checkout.OrderQuote;
import com.rigour.mall.usecase.trade.checkout.PurchaseLine;
import com.rigour.mall.usecase.trade.checkout.QuotedItem;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

/** 用真实货架、折扣、俱乐部账户和签约模板交叉验证预结算，每组配置在独立事务内回滚。 */
@Transactional
class CheckoutPricingMatrixWorkflowTest extends AdminHttpTestSupport {
    @Autowired MiniCheckout checkout;
    @Autowired MiniCart cart;

    @BeforeEach
    void prepareBuyerAndOffers() {
        jdbc.update("""
                INSERT INTO identity_user (id,user_no,display_name,verified_phone,phone_verified_at)
                VALUES (47801,'BUYER47801','测试负责人','13800047801',UTC_TIMESTAMP(6))
                """);
        jdbc.update("""
                INSERT INTO customer_club (id,club_code,name,level_code)
                VALUES (47802,'CLUB47802','测试俱乐部','CHECKOUT')
                """);
        jdbc.update("""
                INSERT INTO customer_club_purchase_role (id,club_id,user_id,role_type,member_name,member_phone,effective_at)
                VALUES (47803,47802,47801,'OWNER','测试负责人','13800047801',UTC_TIMESTAMP(6) - INTERVAL 1 DAY)
                """);
        jdbc.update("""
                INSERT INTO customer_club_address
                    (id,club_id,receiver_name,receiver_phone,province_code,city_code,district_code,detail_address)
                VALUES (47804,47802,'测试收货人','13800047801','410000','410300','410311','测试地址')
                """);
        jdbc.update("UPDATE catalog_sku SET base_price=1.05,sale_uom='PIECE',min_sale_qty=3 WHERE sku_code='CHECK-A'");
        jdbc.update("""
                INSERT INTO catalog_spu (id,code,name,category_code,master_status)
                VALUES (47811,'BOX47811','测试整箱商品','CHECK','ACTIVE')
                """);
        jdbc.update("""
                INSERT INTO catalog_sku (id,product_code,sku_code,spec_summary,base_price,pieces_per_box,sale_uom,min_sale_qty)
                VALUES (47812,'BOX47811','BOX47812','三件装',4.19,3,'BOX',2)
                """);
        // 单件 1.05 × 3，整箱 4.19 × 3 × 2。成交取当前 SKU 基础价，不能使用旧货架展示价。
        jdbc.update("""
                INSERT INTO catalog_listing
                    (id,sale_product_no,channel_code,product_code,sku_code,display_title,sale_price,status,
                     sale_unit_mode,box_qty,case_pack_qty,description,first_published_at,published_at)
                VALUES (47821,'ZS47821','MINI_PROGRAM','CHECK-GOODS','CHECK-A','测试单件',9,'ON_SALE',
                        'SINGLE',1,12,'按件购买',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
                       (47822,'ZS47822','MINI_PROGRAM','BOX47811','BOX47812','测试整箱',20,'ON_SALE',
                        'CASE',3,3,'整箱购买',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                """);
    }

    @ParameterizedTest(name = "七折一分商品各 {0} 件，购物车逆序也逐行与报价一致")
    @CsvSource({"2,0.01,0.02,0.03", "3,0.02,0.02,0.04"})
    void cartAndCashQuoteAllocateTheSameCentToEachOffer(
            int quantity, BigDecimal firstDue, BigDecimal secondDue, BigDecimal payable) {
        discounts(false, BigDecimal.TEN, null, null, new BigDecimal("0.70"));
        jdbc.update("""
                UPDATE catalog_sku SET base_price=0.01, min_sale_qty=1, sale_uom='PIECE'
                WHERE sku_code IN ('CHECK-A','BOX47812')
                """);
        jdbc.update("UPDATE catalog_listing SET sale_unit_mode='SINGLE', box_qty=1 WHERE sale_product_no='ZS47822'");
        var first = new PurchaseLine("ZS47821", "CHECK-A", quantity);
        var second = new PurchaseLine("ZS47822", "BOX47812", quantity);
        cart.add(47801L, 47802L, first, "cart-first-" + quantity);
        var added = cart.add(47801L, 47802L, second, "cart-second-" + quantity);
        var view = cart.get(47801L, 47802L);
        assertThat(view).isEqualTo(added);
        assertThat(view.discountRate()).isEqualByComparingTo("0.70");
        assertThat(view.selectedQuantity()).isEqualTo(2L * quantity);
        assertThat(view.items()).extracting(CartView.CartItem::offerId).containsExactly(second.offerId(), first.offerId());
        var quote = checkout.quote(new OrderIntention(47801L, 47802L, 47804L, OrderSettlementMode.CASH,
                null, CheckoutSource.CART, List.of(second, first)), null);
        assertThat(quote.items().getFirst().linePayableAmount()).isEqualByComparingTo(firstDue);
        assertThat(quote.items().getLast().linePayableAmount()).isEqualByComparingTo(secondDue);
        assertThat(quote.payableAmount()).isEqualByComparingTo(payable);
        assertThat(view.payableAmount()).isEqualByComparingTo(quote.payableAmount());
        assertThat(view.discountAmount()).isEqualByComparingTo(quote.discountAmount());
        for (var item : view.items()) {
            var quoted = quote.items().stream().filter(q -> q.offerId().equals(item.offerId())).findFirst().orElseThrow();
            assertThat(item.cashUnitPrice()).isEqualByComparingTo("0.01");
            assertThat(item.cashLineAmount()).as(item.offerId()).isEqualByComparingTo(quoted.linePayableAmount());
        }

        // 去掉先分摊的商品，后一行按单独购买重新计价，勾选恢复后再次与报价逐行一致。
        var row = view.items().getLast();
        long id = Long.parseLong(row.itemId());
        var reduced = cart.change(47801L, 47802L, List.of(
                new MiniCart.Edit(id, Long.parseLong(row.version()), null, false)));
        assertThat(reduced.items().getLast().cashLineAmount()).isNull();
        assertThat(reduced.items().getFirst().cashLineAmount()).isEqualByComparingTo(firstDue);
        assertThat(reduced.payableAmount()).isEqualByComparingTo(firstDue);
        var restored = cart.change(47801L, 47802L, List.of(
                new MiniCart.Edit(id, Long.parseLong(reduced.items().getLast().version()), null, true)));
        assertThat(restored.items().getFirst().cashLineAmount()).isEqualByComparingTo(secondDue);
        assertThat(restored.items().getLast().cashLineAmount()).isEqualByComparingTo(firstDue);
        assertThat(restored.cartRevision()).isNotEqualTo(view.cartRevision());

        var edits = restored.items().stream().map(line -> new MiniCart.Edit(
                Long.parseLong(line.itemId()), Long.parseLong(line.version()), 3, null)).toList();
        var changed = cart.change(47801L, 47802L, edits);
        assertThat(changed.items()).extracting(CartView.CartItem::cashLineAmount)
                .containsExactly(new BigDecimal("0.02"), new BigDecimal("0.02"));
        assertThat(changed.payableAmount()).isEqualByComparingTo("0.04");
    }

    // 基础与等级择优，不叠加。即使地区授权命中且销售可选更低折扣，系统也不能自动套用它。
    @ParameterizedTest(name = "基础开关 {0}，折数 {1}，销售最低基点 {2}，授权门槛 {3}，等级倍率 {4}")
    @CsvSource({
            "false, 8.27,     , 28.29,      , 28.29, 3.15, 25.14",
            "false, 8.27,     , 28.29, 0.900, 25.46, 2.84, 22.62",
            "false, 8.27, 9100, 28.29,      , 28.29, 3.15, 25.14",
            "false, 8.27, 7000, 28.29, 0.885, 25.04, 2.79, 22.25",
            "true,  8.27,     , 28.29,      , 23.40, 2.61, 20.79",
            "true,  8.27,     , 28.29, 0.820, 23.20, 2.58, 20.62",
            "true,  8.27, 8000, 28.29,      , 23.40, 2.61, 20.79",
            "true,  8.27, 9100, 28.29, 0.885, 23.40, 2.61, 20.79",
            "true,  9.10, 8000, 28.29, 0.885, 25.04, 2.79, 22.25",
            "true,  9.10, 8000, 28.29, 0.700, 19.80, 2.21, 17.59",
            "true,  5.00, 5000, 28.29, 0.500, 14.15, 1.58, 12.57",
            "true,  8.27, 6000, 28.30, 0.900, 23.40, 2.61, 20.79",
            "true, 10.00,     , 28.29,      , 28.29, 3.15, 25.14",
            "true,  0.01,     , 28.29,      ,  0.03, 0.00,  0.03"
    })
    void cashUsesOneBestDiscount(boolean enabled, BigDecimal base, Integer salesMin, BigDecimal threshold,
                                 BigDecimal level, BigDecimal total, BigDecimal piece, BigDecimal box) {
        discounts(enabled, base, salesMin, threshold, level);
        var quote = quote(OrderSettlementMode.CASH, 3, 2);
        assertThat(quote.contractPreview()).isNull();
        assertAmounts(quote, total, piece, box);
    }

    @ParameterizedTest(name = "账期已用 {0}，冻结 {1}，默认授信 {2}，提前提醒 {3}")
    @CsvSource({
            "10.00, 11.71, 0.01,  0",
            "21.71,  0.00, 0.00, 30",
            " 0.00, 21.71, 5000,  7",
            "10.01, 11.71, 0.00,  3",
            "10.00, 11.72, 0.01,  3",
            "10.00, 40.00, 0.01,  3",
            "10.00, 11.70, 0.01,  3"
    })
    void creditChargesOriginalPriceWithoutUsingLegacyBalances(
            BigDecimal used, BigDecimal frozen, BigDecimal defaultLimit, int days) {
        credit(used, frozen, defaultLimit, days);
        var quote = quote(OrderSettlementMode.CREDIT, 3, 2);
        assertAmounts(quote, new BigDecimal("28.29"), new BigDecimal("3.15"), new BigDecimal("25.14"));
        assertThat(quote.contractPreview().content()).contains("提醒 " + days + " 天", "应付 ¥28.29")
                .doesNotContain("额度上限", "¥50.00");
        assertThat(quote.creditTermDays()).isEqualTo(15);
        assertNoReservation(used);
    }

    @ParameterizedTest(name = "新单超过原默认值，保留历史账户 {0}")
    @CsvSource({"true", "false"})
    void largeQuoteDoesNotDependOnAnAccount(boolean existing) {
        credit(BigDecimal.TEN, new BigDecimal("40"), new BigDecimal("50000"), 3);
        if (!existing) jdbc.update("DELETE FROM credit_account WHERE id=47830");
        jdbc.update("UPDATE catalog_sku SET base_price=20000 WHERE sku_code='CHECK-A'");
        var result = quote(OrderSettlementMode.CREDIT, 3, 2);
        assertThat(result.payableAmount()).isEqualByComparingTo("60025.14");
        assertThat(result.contractPreview().content()).doesNotContain("额度上限");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM credit_account WHERE club_code='CLUB47802'",
                Integer.class)).isEqualTo(existing ? 1 : 0);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM credit_reservation WHERE account_id=47830",
                Integer.class)).isZero();
    }

    @ParameterizedTest(name = "账期已用 {0}，冻结 {1}，账户 {2}，档位或模板 {3}")
    @CsvSource({
            " 0.00,  0.00, FROZEN, ACTIVE, 档位不可用",
            " 0.00,  0.00, CLOSED, ACTIVE, 档位不可用",
            "10.00, 11.71, ACTIVE, TERM_DISABLED, 档位不可用",
            "10.00, 11.71, ACTIVE, DRAFT, 合同尚未生效"
    })
    void invalidCreditNeverFallsBackToDiscountedDebt(BigDecimal used, BigDecimal frozen, String status,
                                                     String termState, String reason) {
        credit(used, frozen, new BigDecimal("5000"), 3);
        jdbc.update("UPDATE credit_account SET status=? WHERE id=47830", status);
        if ("TERM_DISABLED".equals(termState)) {
            jdbc.update("UPDATE credit_payment_term_option SET enabled=0 WHERE id=47831");
        } else if ("DRAFT".equals(termState)) {
            jdbc.update("UPDATE contract_template_version SET status='DRAFT',activated_at=NULL WHERE id=47832");
        }
        // 明确冻结或停用仍须拦截，现金报价独立。
        assertThatThrownBy(() -> quote(OrderSettlementMode.CREDIT, 3, 2))
                .isInstanceOf(BizException.class).hasMessageContaining(reason);
        assertThat(quote(OrderSettlementMode.CASH, 3, 2).payableAmount()).isEqualByComparingTo("19.80");
        assertNoReservation(used);
    }

    @ParameterizedTest(name = "单件数 {0}，箱数 {1}，停售 {2}")
    @CsvSource({"2, 2, false, 起订量", "3, 1, false, 起订量", "3, 2, true, 停售"})
    void unavailableLineBlocksEntireQuote(int pieces, int boxes, boolean stopped, String reason) {
        if (stopped) jdbc.update("UPDATE catalog_listing SET status='OFF_SHELF' WHERE id=47822");
        assertThatThrownBy(() -> quote(OrderSettlementMode.CASH, pieces, boxes))
                .isInstanceOf(BizException.class).hasMessageContaining(reason);
    }

    @ParameterizedTest(name = "基础折数 {0}，单件实购 {1} 件，整单不足一分")
    @CsvSource({"0.01, 3", "0.01, 4"})
    void rejectZeroPayableQuote(BigDecimal base, int pieces) {
        discounts(true, base, null, null, null);
        var request = new OrderIntention(47801L, 47802L, 47804L, OrderSettlementMode.CASH,
                null, CheckoutSource.DIRECT, List.of(new PurchaseLine("ZS47821", "CHECK-A", pieces)));
        assertThatThrownBy(() -> checkout.quote(request, null))
                .isInstanceOf(BizException.class).hasMessageContaining("不足一分");
        for (String table : List.of("trade_order", "trade_order_item", "finance_payment_txn",
                "finance_receivable", "finance_receipt", "trade_order_admin_request")) {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class)).as(table).isZero();
        }
    }

    @ParameterizedTest(name = "基础折数 {0}，单件实购 {1} 件，整单恰好一分")
    @CsvSource({"0.01, 5", "0.01, 6"})
    void allowsOneCentQuote(BigDecimal base, int pieces) {
        discounts(true, base, null, null, null);
        var request = new OrderIntention(47801L, 47802L, 47804L, OrderSettlementMode.CASH,
                null, CheckoutSource.DIRECT, List.of(new PurchaseLine("ZS47821", "CHECK-A", pieces)));
        assertThat(checkout.quote(request, null).payableAmount()).isEqualByComparingTo("0.01");
    }

    private void discounts(boolean enabled, BigDecimal base, Integer salesMin, BigDecimal threshold, BigDecimal level) {
        jdbc.update("UPDATE credit_risk_policy SET cash_discount_enabled=?,cash_discount=? WHERE policy_version='ORDER-WARNING'",
                enabled, base);
        if (salesMin != null) {
            jdbc.update("""
                    INSERT INTO catalog_cash_discount_rule
                        (id,rule_code,name,province_codes_json,city_codes_json,min_order_amount,
                         sales_min_rate_bps,sales_max_rate_bps,valid_from,valid_to,enabled)
                    VALUES (47823,'CD47823','地区销售授权',JSON_ARRAY('410000'),JSON_ARRAY('410300'),?,?,9900,
                            UTC_TIMESTAMP(6) - INTERVAL 1 DAY,UTC_TIMESTAMP(6) + INTERVAL 1 DAY,1)
                    """, threshold, salesMin);
        }
        if (level != null) {
            jdbc.update("""
                    INSERT INTO customer_club_level_rule
                        (id,rule_version,level_code,level_name,min_completed_amount,discount_rate,effective_at)
                    VALUES (47824,'v47824','CHECKOUT','测试等级',0,?,UTC_TIMESTAMP(6) - INTERVAL 1 DAY)
                    """, level);
        }
    }

    private void credit(BigDecimal used, BigDecimal frozen, BigDecimal defaultLimit, int days) {
        discounts(true, new BigDecimal("8.27"), 8000, new BigDecimal("28.29"), new BigDecimal("0.70"));
        jdbc.update("UPDATE credit_risk_policy SET default_club_limit=?,warn_before_days=? WHERE policy_version='ORDER-WARNING'",
                defaultLimit, days);
        jdbc.update("""
                INSERT INTO credit_account (id,club_code,credit_limit,used_amount,frozen_amount)
                VALUES (47830,'CLUB47802',50,?,?)
                """, used, frozen);
        jdbc.update("""
                INSERT INTO credit_payment_term_option (id,term_code,term_name,credit_days,contract_template_code)
                VALUES (47831,'ZQ47831','测试账期',15,'MB47831')
                """);
        jdbc.update("""
                INSERT INTO contract_template_version (id,template_code,version_no,title,content_html,status,activated_at)
                VALUES (47832,'MB47831',1,'测试合同','提醒 {{提醒天数}} 天 应付 {{应付金额}}',
                        'ACTIVE',UTC_TIMESTAMP(6) - INTERVAL 1 DAY)
                """);
    }

    private OrderQuote quote(OrderSettlementMode mode, int pieces, int boxes) {
        // 逆序传入，分摊仍按稳定的货架顺序执行。
        return checkout.quote(new OrderIntention(47801L, 47802L, 47804L, mode,
                mode == OrderSettlementMode.CREDIT ? "ZQ47831" : null, CheckoutSource.DIRECT, List.of(
                new PurchaseLine("ZS47822", "BOX47812", boxes), new PurchaseLine("ZS47821", "CHECK-A", pieces))), null);
    }

    private static void assertAmounts(OrderQuote quote, BigDecimal total, BigDecimal piece, BigDecimal box) {
        assertThat(quote.goodsAmount()).isEqualByComparingTo("28.29");
        assertThat(quote.freightAmount()).isZero();
        assertThat(quote.payableAmount()).isEqualByComparingTo(total);
        assertThat(quote.discountAmount()).isEqualByComparingTo(quote.goodsAmount().subtract(total));
        assertThat(quote.items()).extracting(QuotedItem::offerId).containsExactly("ZS47821", "ZS47822");
        assertThat(quote.items()).extracting(QuotedItem::quantity).containsExactly(3, 2);
        assertThat(quote.items()).extracting(QuotedItem::packQty).containsExactly(1, 3);
        assertThat(quote.items()).extracting(QuotedItem::baseUnitQuantity).containsExactly(3, 6);
        assertThat(quote.items().getFirst().linePayableAmount()).isEqualByComparingTo(piece);
        assertThat(quote.items().getLast().linePayableAmount()).isEqualByComparingTo(box);
        for (var line : quote.items()) {
            assertThat(line.linePayableAmount().add(line.lineDiscountAmount()))
                    .isEqualByComparingTo(line.unitPrice().multiply(BigDecimal.valueOf(line.quantity())));
        }
    }

    private void assertNoReservation(BigDecimal originalUsed) {
        assertThat(jdbc.queryForObject("SELECT used_amount FROM credit_account WHERE id=47830", BigDecimal.class))
                .isEqualByComparingTo(originalUsed);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM credit_reservation WHERE account_id=47830", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_order WHERE club_code='CLUB47802'", Integer.class)).isZero();
    }
}
