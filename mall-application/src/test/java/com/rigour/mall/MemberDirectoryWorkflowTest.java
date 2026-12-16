package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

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
                VALUES (98111,'MEM-PENDING','CLUB','CASH','MEMBER-QA','TEST-CLUB',100,100,'PENDING_PAY'),
                       (98112,'MEM-PAID','CLUB','CASH','MEMBER-QA','TEST-CLUB',100,100,'COMPLETED'),
                       (98113,'MEM-PARTIAL','CLUB','CREDIT','MEMBER-QA','TEST-CLUB',100,100,'SHIPPED'),
                       (98114,'MEM-CREDIT','CLUB','CREDIT','MEMBER-QA','TEST-CLUB',100,100,'COMPLETED'),
                       (98115,'MEM-CLOSED','CLUB','CASH','MEMBER-QA','TEST-CLUB',100,100,'CLOSED')
                """);
        jdbc.update("""
                INSERT INTO finance_receivable(id,receivable_no,order_no,club_code,receivable_amount,adjusted_amount,received_amount,status)
                VALUES (98111,'MEM-F1','MEM-PARTIAL','TEST-CLUB',100,20,30,'PARTIAL_PAID'),
                       (98112,'MEM-F2','MEM-CREDIT','TEST-CLUB',100,0,100,'PAID')
                """);
        jdbc.update("""
                INSERT INTO contract_order_agreement(id,contract_no,order_no,club_code,template_code,template_version_no,contract_amount,credit_days,status)
                VALUES (98111,'MEM-C1','MEM-CREDIT','TEST-CLUB','TEST',1,100,30,'SIGNED'),
                       (98112,'MEM-C2','MEM-PARTIAL','TEST-CLUB','TEST',1,100,30,'VOID')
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
                        .isEqualTo(order.get("orderNo").asString().equals("MEM-CREDIT"));
            }
        }
        var updated = admin.write("PUT", USER, Map.of("primaryClubId", 98112, "version", 1), 200);
        assertThat(updated.get("user").get("clubId").asInt()).isEqualTo(98112);
        assertThat(updated.get("user").get("verifiedPhone").asString()).isEqualTo("13900000001");
        assertThat(admin.read("identity/users?keyword=MEMBER-QA&regStart=2026-12-01&regEnd=2026-12-01")
                .get("total").asInt()).isEqualTo(1);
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
        editor.write("PUT", USER, Map.of("verifiedPhone","13800000002","version",version), 400);
        editor.write("PUT", USER, Map.of("primaryClubId",-1,"version",version), 400);
        assertThat(editor.get("identity/users/export").statusCode()).isEqualTo(403);
        assertThat(editor.get("identity/users?regStart=2026-12-02&regEnd=2026-12-01").statusCode()).isEqualTo(400);
    }
}
