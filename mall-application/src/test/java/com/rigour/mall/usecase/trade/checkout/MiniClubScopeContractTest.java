package com.rigour.mall.usecase.trade.checkout;

import static org.assertj.core.api.Assertions.assertThat;

import com.rigour.mall.trade.api.OrderPaymentStatus;
import com.rigour.mall.trade.api.OrderReadFilters;
import com.rigour.mall.trade.api.OrderSettlementMode;
import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.io.Resources;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** 只展开本项目的 MyBatis 映射，不创建会员、俱乐部或单据，不执行 SQL。 */
class MiniClubScopeContractTest {
    private static final Configuration SQL = new Configuration();
    private static final String TRADE = "com.rigour.mall.trade.internal.";
    private static final String MEMBER = TRADE + "MemberOrderMapper.";
    private static final String PAYMENT = "com.rigour.mall.usecase.trade.MiniPaymentPageMapper.";
    private static final String CUSTOMER = "com.rigour.mall.customer.internal.CheckoutCustomerMapper.";
    private static final String CHECKOUT = TRADE + "TradeCheckoutOrderMapper.";
    private static final List<String> READS = List.of(MEMBER + "count", MEMBER + "page",
            PAYMENT + "count", PAYMENT + "rows", PAYMENT + "creditSummary");

    @BeforeAll
    static void readMappers() throws IOException {
        for (String mapper : List.of("TradeOrderReadsMapper", "MemberOrderMapper", "OrderFinanceReadsMapper",
                "MiniPaymentPageMapper", "CheckoutCustomerMapper", "TradeCartMapper", "TradeCheckoutOrderMapper")) {
            String resource = "mapper/" + mapper + ".xml";
            try (var stream = Resources.getResourceAsStream(resource)) {
                new XMLMapperBuilder(stream, SQL, resource, SQL.getSqlFragments()).parse();
            }
        }
    }

    private static String sql(String id, Map<String, Object> params) {
        return SQL.getMappedStatement(id, false).getBoundSql(params).getSql().replaceAll("\\s+", " ").trim();
    }

    // 仅控制 SQL 分支是否有本人条件及 IN 占位符个数，不赋任何业务编号。
    private static Map<String, Object> scope(boolean personal, int clubs) {
        Map<String, Object> params = new HashMap<>();
        if (personal) params.put("userNo", "");
        params.put("clubs", Collections.nCopies(clubs, null));
        params.put("filters", new OrderReadFilters(null, List.of(), List.of(), OrderSettlementMode.CREDIT,
                null, OrderPaymentStatus.UNPAID, null, null, null, null));
        return params;
    }

    @Test
    void creditRoleIsNecessaryButNotSufficient() {
        assertThat(MiniCheckoutSubjects.creditRole("OWNER")).isTrue();
        assertThat(MiniCheckoutSubjects.creditRole("MANAGER")).isTrue();
        assertThat(MiniCheckoutSubjects.creditRole(null)).isFalse();
        assertThat(MiniCheckoutSubjects.creditRole("")).isFalse();
    }

    @Test
    void clubOptionsDeduplicateByClubAndPreferOwnerWithinOneClub() {
        assertThat(sql(CUSTOMER + "purchaseClubs", Map.of()))
                .contains("MAX(r.role_type = 'OWNER')", "GROUP BY c.id, c.club_code, c.name");
        assertThat(sql(CUSTOMER + "club", Map.of("lock", true)))
                .contains("ORDER BY CASE r.role_type WHEN 'OWNER' THEN 0 ELSE 1 END").endsWith("FOR SHARE");
    }

    @Test
    void currentSelectionAndAddressesRejectRevokedOrExpiredMembership() {
        for (String id : List.of("purchaseClubs", "club", "clubAddress", "clubAddresses", "clubProfileAddress")) {
            assertThat(sql(CUSTOMER + id, Map.of("lock", true))).as(id)
                    .contains("r.user_id = ?", "r.member_phone = ?", "r.status = 'ACTIVE'", "r.deleted = 0",
                            "r.effective_at <= UTC_TIMESTAMP(6)", "r.revoked_at > UTC_TIMESTAMP(6)",
                            "r.role_type IN ('OWNER', 'MANAGER')", "c.status = 'ENABLED'", "c.deleted = 0");
        }
        assertThat(sql(CUSTOMER + "clubProfileAddress", Map.of("lock", true))).endsWith("FOR SHARE");
        assertThat(sql(CUSTOMER + "personalAddress", Map.of("lock", true)))
                .contains("a.user_id = ?", "a.id = ?").doesNotContain("customer_club");
    }

    @Test
    void reminderCountsIgnoreDeletedRefundsButKeepUnmatchedSalesRefunds() {
        for (boolean personal : List.of(true, false)) {
            String query = sql(PAYMENT + "creditSummary", scope(personal, 1));
            assertThat(query).contains("NOT EXISTS (SELECT 1 FROM finance_refund_txn f "
                    + "LEFT JOIN finance_payment_txn t ON t.txn_no=f.payment_txn_no "
                    + "WHERE f.order_no = o.order_no AND f.deleted = 0 AND (t.id IS NULL OR t.biz_type='SALES_ORDER'))");
        }
    }

    @Test
    void ownHistoryFilterCannotEnlargeTheBuyerScope() {
        for (String id : READS) {
            for (int count : List.of(0, 1)) {
                var query = sql(id, scope(true, count));
                assertThat(query).as(id).contains("o.user_no = ? AND CAST(o.user_no AS BINARY)=CAST(? AS BINARY)");
                assertThat(query.contains("AND CAST(o.club_code AS BINARY) IN")).as(id).isEqualTo(count == 1);
            }
        }
    }

    @Test
    void twoManagedClubsAreBoundOnceEachInEveryReadPath() {
        for (String id : READS) {
            String normalized = sql(id, scope(false, 2)).replace(" ", "");
            assertThat(normalized).as(id).contains("o.club_codeIN(?,?)",
                    "ANDCAST(o.club_codeASBINARY)IN(CAST(?ASBINARY),CAST(?ASBINARY))")
                    .doesNotContain("o.user_no=?");
        }
    }

    @Test
    void onlyOneManagedClubLeavesOneBindingEvenWhenThereAreOtherPurchases() {
        for (String id : READS) {
            assertThat(sql(id, scope(false, 1)).replace(" ", "")).as(id)
                    .contains("o.club_codeIN(?)ANDCAST(o.club_codeASBINARY)IN(CAST(?ASBINARY))");
        }
    }

    @Test
    void revokedManagementCannotReturnAllOrdersOrAllCreditBalances() {
        for (String id : READS) {
            assertThat(sql(id, scope(false, 0)).replace(" ", "")).as(id)
                    .contains("WHERE1=0ANDo.deleted=0");
        }
    }

    @Test
    void everyCartReadAndMutationKeepsBothScopeBindings() {
        Map<String, Object> params = Map.of("itemIds", Collections.singletonList(null),
                "lines", Collections.singletonList(null), "lock", true);
        for (String id : List.of("items", "lockSku", "lockItems", "update", "remove", "clear")) {
            assertThat(sql(TRADE + "TradeCartMapper." + id, params)).as(id)
                    .contains("cart.user_no = ? AND cart.club_code = ? AND cart.deleted = 0");
        }
        assertThat(sql(TRADE + "TradeCartMapper.insert", params)).contains("id, user_no, club_code, sale_product_no");
    }

    @Test
    void checkoutOnlyConsumesMatchingSelectedRowsFromOneBuyerAndOneClub() {
        var lines = sql(CHECKOUT + "eligibleCartLines", Map.of("items", Collections.singletonList(null)));
        assertThat(lines).contains("cart.id", "cart.version", "ORDER BY cart.id DESC");
        for (String id : List.of("eligibleCartLines", "deductCart", "deleteEmptyCartRows")) {
            var query = sql(CHECKOUT + id, Map.of("items", Collections.singletonList(null)));
            if (!id.equals("deleteEmptyCartRows")) {
                assertThat(query).as(id).contains("MOD(cart.quantity, NULLIF(ordered.pack_qty, 0)) = 0");
            }
            assertThat(query).as(id).contains("cart.user_no = ? AND cart.club_code = ? AND cart.selected = 1",
                    "ordered.sku_code = cart.sku_code AND ordered.sale_product_no = cart.sale_product_no",
                    id.equals("deleteEmptyCartRows") ? "cart.quantity = 0" : "cart.quantity >= ordered.ordered_qty");
        }
    }

    @Test
    void approvalIsBoundToBuyerClubOwnerQuoteAndOneOrderButReplayIsBuyerScoped() {
        assertThat(sql(CHECKOUT + "bindApproval", Map.of()))
                .contains("o.user_no = v.buyer_no AND o.club_code = v.club_code", "v.checkout_token_hash = ?",
                        "v.buyer_no = ? AND v.club_code = ? AND v.target_phone = ?", "v.approval_token_hash = ?",
                        "v.order_no IS NULL", "v.status = 'VERIFIED'", "v.expires_at > UTC_TIMESTAMP(6)");
        assertThat(sql(CHECKOUT + "lockReplay", Map.of()))
                .contains("r.request_key = ? AND o.user_no = ?", "o.club_code");
    }
}
