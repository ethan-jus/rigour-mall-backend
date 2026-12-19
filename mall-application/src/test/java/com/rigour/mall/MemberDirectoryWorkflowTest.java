package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;

import com.rigour.mall.support.api.SupportDesk;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class MemberDirectoryWorkflowTest extends AdminHttpTestSupport {
    private final Browser admin = new Browser();
    private static final String USER = "identity/users/98111";

    @BeforeEach
    void login() throws Exception {
        admin.login("developer", BOOTSTRAP, 200);
        jdbc.update("""
                INSERT IGNORE INTO identity_user(id,user_no,display_name,verified_phone,phone_verified_at,created_at)
                VALUES (98111,'MEMBER-QA','档案测试','13900000001',UTC_TIMESTAMP(),'2026-11-30 17:30:00')
                """);
        jdbc.update("""
                INSERT IGNORE INTO customer_club(id,club_code,name)
                VALUES (98111,'TEST-CLUB','订单归属'),(98112,'OTHER-CLUB','指定归属')
                """);
    }

    @Test
    void afterSaleSummariesDistinguishGiftsFromLegacySalesWithTheSameId() throws Exception {
        jdbc.update("""
                INSERT INTO trade_order_item (id,order_no,sale_product_no,product_code,sku_code,spu_name_snapshot,
                    sku_spec_snapshot,ordered_qty,unit_price,line_payable_amount)
                VALUES (98601,'DD98601','QA-SALE','QA-SPU','QA-SKU','实购商品','标准',1,10,10)
                """);
        jdbc.update("""
                INSERT INTO trade_order_gift (id,order_no,rule_no,sku_code,gift_name_snapshot,planned_qty)
                VALUES (98601,'DD98601','QA-RULE','QA-GIFT','赠送商品',1)
                """);
        jdbc.update("""
                INSERT INTO aftersale_request
                    (id,aftersale_no,order_no,user_no,club_code,aftersale_type,reason_code)
                VALUES (98601,'MEM-GIFT','DD98601','MEMBER-QA','TEST-CLUB','EXCHANGE','DAMAGED'),
                       (98602,'MEM-OLD','DD98601','MEMBER-QA','TEST-CLUB','EXCHANGE','DAMAGED')
                """);
        jdbc.update("""
                INSERT INTO aftersale_request_item (id,aftersale_no,order_item_id,sku_code,item_kind,applied_qty)
                VALUES (98601,'MEM-GIFT',98601,'QA-GIFT','GIFT',1),
                       (98602,'MEM-OLD',98601,'QA-SKU',NULL,1)
                """);
        for (String url : List.of(USER, "customer/clubs/98111")) {
            var records = admin.read(url).get("afterSales");
            assertThat(records.get(0).path("goodsSummary").asString()).isEqualTo("实购商品 × 1");
            assertThat(records.get(1).path("goodsSummary").asString()).isEqualTo("赠送商品 × 1");
        }
    }

    @Test
    void browseDurationDistinguishesUnknownFromZero() throws Exception {
        jdbc.update("""
                INSERT INTO operations_user_browse_event (id,user_id,spu_id,duration_seconds,browsed_at)
                VALUES (98111,98111,98111,NULL,'2026-11-30 16:00:00'),(98112,98111,98111,0,'2026-11-30 16:10:00'),
                       (98113,98111,98111,65,'2026-11-30 16:20:00')
                """);
        var logs = admin.read(USER).get("browseLogs");
        assertThat(logs.get(0).get("durationSeconds").asInt()).isEqualTo(65);
        assertThat(logs.get(1).get("durationSeconds").asInt()).isZero();
        assertThat(logs.get(2).path("durationSeconds").isNumber()).isFalse();
    }

    @Test
    void paymentTotalsAndDetailsAgree() throws Exception {
        jdbc.update("""
                INSERT INTO trade_order(id,order_no,order_type,pay_mode,user_no,club_code,goods_amount,payable_amount,status)
                VALUES (98111,'DD98111','CLUB','CASH','MEMBER-QA','TEST-CLUB',100,100,'PENDING_PAY'),
                       (98112,'DD98112','CLUB','CASH','MEMBER-QA','TEST-CLUB',100,100,'COMPLETED'),
                       (98113,'DD98113','CLUB','CREDIT','MEMBER-QA','TEST-CLUB',100,100,'SHIPPED'),
                       (98114,'DD98114','CLUB','CREDIT','MEMBER-QA','TEST-CLUB',100,100,'COMPLETED'),
                       (98115,'DD98115','CLUB','CASH','MEMBER-QA','TEST-CLUB',100,100,'CLOSED')
                """);
        jdbc.update("""
                INSERT INTO finance_receivable(id,receivable_no,order_no,club_code,receivable_amount,adjusted_amount,received_amount,status)
                VALUES (98111,'AR98111','DD98113','TEST-CLUB',100,20,30,'PARTIAL_PAID'),
                       (98112,'AR98112','DD98114','TEST-CLUB',100,0,100,'PAID')
                """);
        jdbc.update("""
                INSERT INTO contract_order_agreement(id,contract_no,order_no,club_code,template_code,template_version_no,contract_amount,credit_days,status)
                VALUES (98111,'HT98114','DD98114','TEST-CLUB','CT-30',1,100,30,'SIGNED'),
                       (98112,'HT98113','DD98113','TEST-CLUB','CT-30',1,100,30,'VOID')
                """);
        for (String url : List.of(USER, "customer/clubs/98111")) {
            var detail = admin.read(url);
            var item = detail.get(url.equals(USER) ? "user" : "club");
            assertThat(item.get("paidAmount").asInt()).isEqualTo(200);
            assertThat(item.get("paidOrderCount").asInt()).isEqualTo(2);
            assertThat(item.get("accountUnpaidAmount").asInt()).isEqualTo(50);
            assertThat(detail.get("paidOrders").size()).isEqualTo(2);
            assertThat(detail.get("accountOrders").size()).isEqualTo(2);
            assertThat(item.get("contractCount").asInt()).isEqualTo(1);
            for (var order : detail.get("accountOrders")) {
                assertThat(order.get("hasContract").asBoolean())
                        .isEqualTo(order.get("orderNo").asString().equals("DD98114"));
            }
        }
        var updated = admin.write("PUT", USER, Map.of("primaryClubId", 98112, "version", 1), 200);
        assertThat(updated.get("user").get("clubId").asInt()).isEqualTo(98112);
        assertThat(updated.get("user").get("verifiedPhone").asString()).isEqualTo("13900000001");
        assertThat(admin.read("identity/users?keyword=MEMBER-QA&regStart=2026-12-01&regEnd=2026-12-01")
                .get("total").asInt()).isEqualTo(1);
    }

    @Test
    void invoiceHistorySeparatesRequestsAndHonorsMemberScope() throws Exception {
        jdbc.update("""
                INSERT INTO identity_user(id,user_no,display_name)
                VALUES (98211,'MEM-INVOICE','开票验收会员'), (98212,'MI-OTHER','其他开票会员')
                """);
        jdbc.update("""
                INSERT INTO customer_club(id,club_code,name)
                VALUES (98211,'CLUB-INVOICE','开票验收俱乐部'), (98212,'MI-OTHER-CLUB','其他开票俱乐部')
                """);
        jdbc.update("""
                INSERT INTO trade_order(id,order_no,order_type,pay_mode,user_no,club_code,goods_amount,payable_amount,status)
                VALUES (98211,'DD98211','CLUB','CASH','MEM-INVOICE','CLUB-INVOICE',100,100,'COMPLETED'),
                       (98212,'DD98212','CLUB','CASH','MEM-INVOICE','CLUB-INVOICE',150,150,'COMPLETED'),
                       (98213,'DD98213','CLUB','CASH','MI-OTHER','MI-OTHER-CLUB',200,200,'COMPLETED')
                """);
        String user = "identity/users/98211";
        String club = "customer/clubs/98211";
        assertThat(admin.read(user).get("invoices").size()).isZero();
        assertThat(admin.read(club).get("invoices").size()).isZero();
        jdbc.update("""
                INSERT INTO finance_invoice_request
                    (id,request_no,user_no,club_code,invoice_type,title,total_amount,status,created_at)
                VALUES (98211,'KP98311','MEM-INVOICE','CLUB-INVOICE','VAT_NORMAL','合并开票',250,'ISSUED','2026-12-11'),
                       (98212,'KP98312','MEM-INVOICE','CLUB-INVOICE','VAT_SPECIAL','等待补充',100,'NEED_SUPPLEMENT','2026-12-12'),
                       (98213,'KP98313','MEM-INVOICE','CLUB-INVOICE','VAT_NORMAL','申请被拒',100,'REJECTED','2026-12-13'),
                       (98214,'KP98314','MEM-INVOICE','CLUB-INVOICE','VAT_NORMAL','申请取消',100,'CANCELLED','2026-12-14'),
                       (98215,'KP98315','MEM-INVOICE','CLUB-INVOICE','VAT_NORMAL','待开票',100,'PENDING','2026-12-15'),
                       (98216,'KP98316','MI-OTHER','MI-OTHER-CLUB','VAT_NORMAL','其他会员申请',200,'PENDING','2026-12-16')
                """);
        jdbc.update("""
                INSERT INTO finance_invoice_order (id,request_no,order_no,applied_amount)
                VALUES (98211,'KP98311','DD98211',100),(98212,'KP98311','DD98212',150),
                       (98213,'KP98312','DD98211',100),(98214,'KP98312','DD98213',200)
                """);
        jdbc.update("""
                INSERT INTO finance_invoice_document (id,request_no,invoice_no,amount,status,issued_at)
                VALUES (98211,'KP98311','FP98411',250,'ISSUED','2026-12-11 09:00:00')
                """);
        jdbc.update("""
                INSERT INTO finance_invoice_document_order (id,invoice_no,order_no,allocated_amount)
                VALUES (98211,'FP98411','DD98211',100),(98212,'FP98411','DD98212',150)
                """);
        for (String url : List.of(user, club)) {
            var page = admin.read(url);
            var items = page.get("invoices");
            assertThat(page.get(url.equals(user) ? "user" : "club").get("invoiceCount").asInt()).isEqualTo(5);
            assertThat(items.valueStream().map(item -> item.get("requestNo").asString()))
                    .containsExactly("KP98315", "KP98314", "KP98313", "KP98312", "KP98311");
            assertThat(items.at("/0/status").asString()).isEqualTo("PENDING");
            assertThat(items.at("/0/orderNos").isNull()).isTrue();
            assertThat(items.at("/1/status").asString()).isEqualTo("NOT_APPLIED");
            assertThat(items.at("/2/status").asString()).isEqualTo("NOT_APPLIED");
            assertThat(items.at("/3/status").asString()).isEqualTo("PENDING");
            assertThat(items.at("/3/invoiceType").asString()).isEqualTo("VAT_SPECIAL");
            assertThat(items.at("/3/orderNos").asString()).isEqualTo("DD98211");
            assertThat(items.at("/4/status").asString()).isEqualTo("ISSUED");
            assertThat(items.at("/4/invoiceType").asString()).isEqualTo("VAT_NORMAL");
            assertThat(items.at("/4/orderNos").asString()).isEqualTo("DD98211,DD98212");
            assertThat(items.at("/4/totalAmount").asInt()).isEqualTo(250);
        }
        jdbc.update("""
                INSERT INTO finance_invoice_document
                    (id,request_no,invoice_no,doc_type,red_for_invoice_no,amount,status,issued_at)
                VALUES (98212,'KP98311','FP98412','RED','FP98411',-250,'ISSUED','2026-12-15 10:00:00')
                """);
        for (String url : List.of(user, club)) {
            assertThat(admin.read(url).at("/invoices/4/status").asString()).isEqualTo("NOT_APPLIED");
        }
    }

    @Test
    void userEditorCannotChangeAccountStateOrVerifiedIdentity() throws Exception {
        admin.write("POST", "system/roles", Map.of("code","USER_EDITOR","name","资料维护","enabled",true,
                "grants", List.of(grant("users","ALL"), grant("users.edit","ALL"))), 201);
        admin.write("POST", "system/accounts", account("user-editor", 1L, "USER_EDITOR"), 201);
        var editor = new Browser();
        editor.login("user-editor", EMPLOYEE_PASSWORD, 200);
        int version = editor.read(USER).get("user").get("version").asInt();
        editor.write("PUT", USER, Map.of("status","FROZEN","version",version), 403);
        editor.write("PUT", USER + "/status", Map.of("status","FROZEN","version",version), 403);
        editor.write("DELETE", USER + "?version=" + version, null, 403);
        editor.write("PUT", USER, Map.of("verifiedPhone","13800000002","version",version), 400);
        editor.write("PUT", USER, Map.of("primaryClubId",-1,"version",version), 400);
        assertThat(editor.get("identity/users/export").statusCode()).isEqualTo(403);
        assertThat(editor.get("identity/users?regStart=2026-12-02&regEnd=2026-12-01").statusCode()).isEqualTo(400);
    }

    @Test
    void directoryFiltersTreatWildcardsLiterallyAndValidatePageBounds() throws Exception {
        for (String path : List.of("identity/users", "customer/clubs")) {
            assertThat(admin.get(path + "?page=0").statusCode()).isEqualTo(400);
            assertThat(admin.get(path + "?size=101").statusCode()).isEqualTo(400);
            assertThat(admin.read(path + "?keyword=%25_").get("total").asInt()).isZero();
            var beyond = admin.read(path + "?page=100&size=20");
            assertThat(beyond.get("items").size()).isZero();
            assertThat(beyond.get("total").asInt()).isPositive();
        }
        assertThat(admin.download("master-data/clubs/template").statusCode()).isEqualTo(200);
        assertThat(admin.download("master-data/clubs/export").statusCode()).isEqualTo(200);
        assertThat(admin.download("identity/users/export?format=xlsx").body()).startsWith((byte) 'P', (byte) 'K');
    }

    @Test
    void deleteRemovesOnlyTheAuthorizedDirectoryEntryAndKeepsIdentityAndOrders(@Autowired SupportDesk desk) throws Exception {
        jdbc.update("""
                INSERT INTO identity_user(id,user_no,display_name,version)
                VALUES (98178,'QA-DELETE-02','删除测试',3)
                """);
        jdbc.update("""
                INSERT INTO trade_order(id,order_no,order_type,pay_mode,user_no,goods_amount,payable_amount,status)
                VALUES (98178,'DD98178','PERSONAL','CASH','QA-DELETE-02',100,100,'COMPLETED')
                """);
        admin.write("POST", "system/roles", Map.of("code","USER_REMOVER","name","档案移除","enabled",true,
                "grants", List.of(grant("users","ALL"), grant("users.delete","ALL"))), 201);
        admin.write("POST", "system/accounts", account("user-remover", 1L, "USER_REMOVER"), 201);
        var remover = new Browser();
        remover.login("user-remover", EMPLOYEE_PASSWORD, 200);
        String path = "identity/users/98178";
        String filtered = "identity/users?keyword=QA-DELETE-02";
        int before = admin.read("identity/users/summary").get("totalUsers").asInt();
        remover.write("DELETE", path + "?version=2", null, 409);
        assertThat(admin.read(filtered).get("total").asInt()).isEqualTo(1);
        remover.write("DELETE", path + "?version=3", null, 204);
        remover.write("DELETE", path + "?version=3", null, 404);
        assertThat(admin.get(path).statusCode()).isEqualTo(404);
        admin.write("PUT", path, Map.of("version", 3, "displayName", "旧表单"), 404);
        assertThat(admin.read(filtered).get("total").asInt()).isZero();
        assertThat(admin.read("identity/users/summary").get("totalUsers").asInt()).isEqualTo(before - 1);
        assertThat(admin.get("identity/users/export?keyword=QA-DELETE-02").body()).doesNotContain("QA-DELETE-02");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM identity_user WHERE id=98178 AND directory_deleted_at IS NOT NULL
                  AND deleted=0 AND status='ACTIVE' AND version=3 AND updated_by IS NOT NULL
                """, Integer.class)).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_order WHERE id=98178 AND deleted=0",
                Integer.class)).isOne();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM iam_audit WHERE action_name='删除用户'
                  AND target LIKE 'QA-DELETE-02%' AND result='SUCCESS'
                """, Integer.class)).isOne();

        var ticket = desk.submit(98178, new SupportDesk.Submission("其他问题", "订单咨询", "请查询", "DD98178"),
                "directory-submit");
        var conversation = desk.forCustomer(98178, ticket.id());
        desk.respond(98178, ticket.id(), SupportDesk.CustomerAction.message,
                new SupportDesk.Change(conversation.ticket().version(), "补充说明", null, null), "directory-reply");
        assertThat(desk.forCustomer(98178, ticket.id()).messages()).extracting(SupportDesk.Message::text)
                .containsExactly("请查询", "补充说明");
    }
}
