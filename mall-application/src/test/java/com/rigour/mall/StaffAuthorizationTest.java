package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.jdbc.Sql;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Testcontainers
@ActiveProfiles("local")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class StaffAuthorizationTest {
    @Container static final MySQLContainer mysql = new MySQLContainer("mysql:8.4.13.1");

    @Container
    static final GenericContainer<?> redis =
            new GenericContainer<>("redis:8.2.11").withExposedPorts(6379);

    private static final String BOOTSTRAP = UUID.randomUUID().toString();
    private static final String EMPLOYEE_PASSWORD =
            "T8" + UUID.randomUUID().toString().substring(0, 12);
    private static final String API = "/api/admin/v1/";
    @LocalServerPort int port;
    @Autowired ObjectMapper json;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url", mysql::getJdbcUrl);
        p.add("spring.datasource.username", mysql::getUsername);
        p.add("spring.datasource.password", mysql::getPassword);
        p.add("spring.data.redis.host", redis::getHost);
        p.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
        p.add("spring.flyway.enabled", () -> "true");
        p.add("mall.dev.username", () -> "developer");
        p.add("mall.dev.password", () -> BOOTSTRAP);
    }

    private class Browser {
        private final HttpClient http = HttpClient.newHttpClient();
        private String bearerToken;

        HttpResponse<String> get(String path) throws Exception {
            var builder = HttpRequest.newBuilder(uri(path)).GET();
            if (bearerToken != null) {
                builder.header("Authorization", "Bearer " + bearerToken);
            }
            return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        }

        JsonNode read(String path) throws Exception {
            var reply = get(path);
            assertThat(reply.statusCode()).as(path + ": " + reply.body()).isEqualTo(200);
            return json.readTree(reply.body());
        }

        HttpResponse<String> send(String path, String method, Object body) throws Exception {
            String payload = body == null ? "" : json.writeValueAsString(body);
            var builder =
                    HttpRequest.newBuilder(uri(path))
                            .header("Content-Type", "application/json")
                            .method(method, HttpRequest.BodyPublishers.ofString(payload));
            if (bearerToken != null) {
                builder.header("Authorization", "Bearer " + bearerToken);
            }
            return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        }

        JsonNode write(String method, String path, Object body, int expected) throws Exception {
            var reply = send(path, method, body);
            assertThat(reply.statusCode())
                    .as(method + " " + path + ": " + reply.body())
                    .isEqualTo(expected);
            return reply.body().isBlank() ? null : json.readTree(reply.body());
        }

        void login(String username, String password, int expected) throws Exception {
            var response =
                    send("auth/login", "POST", Map.of("username", username, "password", password));
            int normalizedExpected = expected == 204 ? 200 : expected;
            assertThat(response.statusCode())
                    .as("login " + username + ": " + response.body())
                    .isEqualTo(normalizedExpected);
            if (response.statusCode() == 200) {
                this.bearerToken = json.readTree(response.body()).get("accessToken").asString();
            }
        }
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + API + path);
    }

    private Map<String, String> grant(String code, String scope) {
        return Map.of("code", code, "scope", scope);
    }

    private Map<String, Object> role(String scope, int version) {
        return Map.of(
                "code",
                "TEAM_REVIEW",
                "name",
                "库内复核",
                "enabled",
                true,
                "version",
                version,
                "grants",
                List.of(
                        grant("overview", "SELF"),
                        grant("accounts", scope),
                        grant("accounts.export", "SELF"),
                        grant("logs", scope),
                        grant("logs.export", "SELF"),
                        grant("warehouses", "UNIT"),
                        grant("warehouseDetail", "UNIT"),
                        grant("password", "SELF"),
                        grant("password.change", "SELF")));
    }

    private Map<String, Object> account(String username, long unit, String code) {
        return Map.of(
                "username",
                username,
                "name",
                username,
                "password",
                EMPLOYEE_PASSWORD,
                "roles",
                List.of(code),
                "units",
                List.of(unit));
    }

    @Test
    void changingLoginInvalidatesPreviousSessionsAndReservesOldName() throws Exception {
        var admin = new Browser();
        admin.login("developer", BOOTSTRAP, 204);
        var before = account("rename-before", 1L, "WAREHOUSE");
        var id = admin.write("POST", "system/accounts", before, 201).get("id").asString();
        var employee = new Browser();
        employee.login("rename-before", EMPLOYEE_PASSWORD, 204);

        var edit = new HashMap<>(before);
        edit.remove("password");
        edit.put("version", 1);
        edit.put("username", "rename-after");
        admin.write("PUT", "system/accounts/" + id, edit, 204);

        assertThat(employee.get("session/me").statusCode()).isEqualTo(401);
        employee.login("rename-after", EMPLOYEE_PASSWORD, 204);
        admin.write("POST", "system/accounts", before, 409);
    }

    @Test
    void prototypeBusinessPagesHaveDedicatedRoutesAndFollowRoleGrants() throws Exception {
        var admin = new Browser();
        admin.login("developer", BOOTSTRAP, 204);
        var links = new HashMap<String, JsonNode>();
        for (var menu : admin.read("session/me").get("menus")) {
            if (!menu.get("permissionCode").isNull()) {
                links.put(menu.get("permissionCode").asString(), menu);
            }
        }
        for (String code :
                List.of(
                        "mallDataCenter",
                        "users",
                        "clubs",
                        "suppliers",
                        "categories",
                        "products",
                        "stockPlans",
                        "arrivals",
                        "onSale",
                        "orders",
                        "receivables",
                        "payables",
                        "invoicePending",
                        "invoiceDone",
                        "hawkUsers",
                        "hawkClubs",
                        "banners")) {
            assertThat(links).containsKey(code);
            assertThat(links.get(code).get("path").asString()).isEqualTo("/modules/" + code);
            assertThat(links.get(code).get("viewKey").asString())
                    .isEqualTo(Character.toUpperCase(code.charAt(0)) + code.substring(1));
        }

        var id =
                admin.write(
                                "POST",
                                "system/accounts",
                                account("menu-finance", 1L, "FINANCE"),
                                201)
                        .get("id")
                        .asString();
        try {
            var finance = new Browser();
            finance.login("menu-finance", EMPLOYEE_PASSWORD, 204);
            var session = finance.read("session/me");
            var paths = new ArrayList<String>();
            for (var menu : session.get("menus")) {
                if (!menu.get("path").isNull()) paths.add(menu.get("path").asString());
            }
            assertThat(paths)
                    .contains(
                            "/modules/receivables",
                            "/modules/payables",
                            "/modules/invoicePending",
                            "/modules/invoiceDone")
                    .doesNotContain("/modules/orders", "/system/accounts");
            assertThat(session.get("permissions").has("orders")).isFalse();
        } finally {
            admin.write("DELETE", "system/accounts/" + id + "?version=1", null, 204);
        }
    }

    @Test
    void locksAfterFiveFailedLoginsAndProtectsRoleDelegation() throws Exception {
        var admin = new Browser();
        admin.login("developer", BOOTSTRAP, 204);
        var limited =
                Map.of(
                        "code",
                        "ROLE_EDITOR",
                        "name",
                        "授权维护",
                        "enabled",
                        true,
                        "grants",
                        List.of(grant("roles", "ALL"), grant("roles.create", "ALL")));
        admin.write("POST", "system/roles", limited, 201);
        var accountId =
                admin.write(
                                "POST",
                                "system/accounts",
                                account("role-editor", 1L, "ROLE_EDITOR"),
                                201)
                        .get("id")
                        .asString();
        var editor = new Browser();
        editor.login("role-editor", EMPLOYEE_PASSWORD, 204);
        editor.write(
                "POST",
                "system/roles",
                Map.of(
                        "code",
                        "EXCESS",
                        "name",
                        "超范围角色",
                        "enabled",
                        true,
                        "grants",
                        List.of(grant("accounts", "ALL"))),
                403);
        admin.write(
                "POST",
                "system/roles",
                Map.of(
                        "code",
                        "ORPHAN",
                        "name",
                        "操作项校验",
                        "enabled",
                        true,
                        "grants",
                        List.of(grant("logs.export", "SELF"))),
                400);
        admin.write(
                "POST",
                "system/roles",
                Map.of(
                        "code",
                        "TOO_WIDE",
                        "name",
                        "按钮范围校验",
                        "enabled",
                        true,
                        "grants",
                        List.of(grant("logs", "SELF"), grant("logs.export", "ALL"))),
                400);
        var locked = new Browser();
        for (int attempt = 0; attempt < 5; attempt++) locked.login("role-editor", "incorrect", 401);
        locked.login("role-editor", EMPLOYEE_PASSWORD, 429);
        String replacement = "N7" + UUID.randomUUID().toString().substring(0, 12);
        admin.write(
                "PUT",
                "system/accounts/" + accountId + "/password",
                Map.of("version", 1, "password", replacement),
                204);
        locked.login("role-editor", replacement, 204);
        admin.write("DELETE", "system/accounts/" + accountId + "?version=2", null, 204);
        admin.write("DELETE", "system/roles/ROLE_EDITOR?version=1", null, 204);
    }

    @Test
    @Sql("/supply-fixtures.sql")
    void menusActionsRowsAndSessionChangesFollowDatabaseGrants() throws Exception {
        var admin = new Browser();
        admin.login("developer", BOOTSTRAP, 204);
        assertThat(admin.read("system/roles").size()).isEqualTo(6);
        var northStr =
                admin.write("POST", "system/units", Map.of("kind", "WAREHOUSE", "name", "范围甲"), 201)
                        .get("id")
                        .asString();
        long north = Long.parseLong(northStr);
        var southStr =
                admin.write("POST", "system/units", Map.of("kind", "WAREHOUSE", "name", "范围乙"), 201)
                        .get("id")
                        .asString();
        long south = Long.parseLong(southStr);
        // 动态单仓菜单要求授权单元已经绑定启用的业务仓，避免空单元成为可办理入口。
        assertThat(admin.read("auth/me").get("menus").toString()).doesNotContain(northStr, southStr);
        for (var entry : Map.of(northStr, "范围甲", southStr, "范围乙").entrySet()) {
            var warehouse = new HashMap<>(AdminHttpTestSupport.warehouseForm(entry.getValue()));
            warehouse.put("iamUnitId", entry.getKey());
            admin.write("POST", "supply/warehouses", warehouse, 201);
        }
        admin.write("POST", "system/roles", role("UNIT", 0), 201);
        var readerId =
                admin.write(
                                "POST",
                                "system/accounts",
                                account("team-reader", north, "TEAM_REVIEW"),
                                201)
                        .get("id")
                        .asString();
        admin.write("POST", "system/accounts", account("team-peer", north, "WAREHOUSE"), 201);
        var otherId =
                admin.write(
                                "POST",
                                "system/accounts",
                                account("other-team", south, "WAREHOUSE"),
                                201)
                        .get("id")
                        .asString();

        var reader = new Browser();
        reader.login("team-reader", EMPLOYEE_PASSWORD, 204);
        var other = new Browser();
        other.login("other-team", EMPLOYEE_PASSWORD, 204);
        var me = reader.read("session/me");
        assertThat(me.get("permissions").has("accounts")).isTrue();
        assertThat(me.get("permissions").has("accounts.create")).isFalse();
        assertThat(me.get("menus").toString())
                .contains(northStr)
                .doesNotContain(southStr, "/system/menus");
        assertThat(reader.read("system/accounts").get("total").asLong()).isEqualTo(2);
        var filters = reader.read("system/account-options").get("filterRoles");
        assertThat(filters.size()).isEqualTo(2);
        for (var filter : filters) {
            assertThat(filter.get("code").asString()).isIn("TEAM_REVIEW", "WAREHOUSE");
            assertThat(filter.get("accountCount").asLong()).isEqualTo(1);
        }
        var accountExport = reader.get("system/accounts/export");
        assertThat(accountExport.statusCode()).isEqualTo(200);
        assertThat(accountExport.body())
                .contains("team-reader")
                .doesNotContain("team-peer", "other-team", "developer");
        assertThat(reader.read("system/accounts").get("items").get(0).get("actions").size())
                .isZero();
        assertThat(reader.read("system/accounts/summary").get("total").asLong()).isEqualTo(2);
        assertThat(reader.get("system/accounts/" + otherId).statusCode()).isEqualTo(404);
        assertThat(reader.get("system/warehouses/" + south).statusCode()).isEqualTo(404);
        reader.write("POST", "system/accounts", account("unused", north, "WAREHOUSE"), 403);
        assertThat(reader.get("system/menu-catalog").statusCode()).isEqualTo(403);
        var audit = reader.read("system/logs");
        assertThat(audit.get("items").toString())
                .contains("team-reader")
                .doesNotContain("other-team", "developer");
        var csv = reader.get("system/logs/export");
        assertThat(csv.statusCode()).isEqualTo(200);
        assertThat(csv.body()).contains("team-reader").doesNotContain("other-team", "developer");

        var alias =
                Map.of(
                        "parentId",
                        112L,
                        "title",
                        "员工名册",
                        "path",
                        "/staff-directory",
                        "sortOrder",
                        3,
                        "enabled",
                        true,
                        "sourceType",
                        "STATIC",
                        "permissionCode",
                        "accounts");
        String menu = admin.write("POST", "system/menus", alias, 201).get("id").asString();
        assertThat(reader.read("session/me").get("menus").toString()).contains("/staff-directory");
        admin.write("DELETE", "system/menus/" + menu + "?version=1", null, 204);
        assertThat(reader.read("session/me").get("menus").toString())
                .doesNotContain("/staff-directory");

        admin.write("PUT", "system/roles/TEAM_REVIEW", role("SELF", 1), 204);
        admin.write("PUT", "system/roles/TEAM_REVIEW", role("UNIT", 1), 409);
        var ownRoles = reader.read("system/account-options").get("filterRoles");
        assertThat(ownRoles.size()).isEqualTo(1);
        assertThat(ownRoles.get(0).get("code").asString()).isEqualTo("TEAM_REVIEW");
        assertThat(reader.read("system/accounts").get("items").size()).isEqualTo(1);
        assertThat(reader.read("system/accounts").get("items").get(0).get("id").asString())
                .isEqualTo(readerId);
        assertThat(
                        admin.read(
                                        "system/logs?area="
                                                + URLEncoder.encode("角色授权", StandardCharsets.UTF_8))
                                .get("items")
                                .toString())
                .contains("变更前", "accounts=SELF");
        admin.write("DELETE", "system/roles/TEAM_REVIEW?version=2", null, 409);
        admin.write("DELETE", "system/roles/FINANCE?version=1", null, 409);

        String replacement = "F8" + UUID.randomUUID().toString().substring(0, 12);
        admin.write(
                "PUT",
                "system/accounts/" + readerId + "/password",
                Map.of("version", 1, "password", replacement),
                204);
        assertThat(reader.get("session/me").statusCode()).isEqualTo(401);
        reader.login("team-reader", EMPLOYEE_PASSWORD, 401);
        reader.login("team-reader", replacement, 204);
        var another = new Browser();
        another.login("team-reader", replacement, 204);
        reader.write(
                "POST",
                "session/password",
                Map.of("oldPassword", replacement, "newPassword", EMPLOYEE_PASSWORD),
                204);
        assertThat(another.get("session/me").statusCode()).isEqualTo(401);
        reader.login("team-reader", EMPLOYEE_PASSWORD, 204);
        admin.write(
                "PUT",
                "system/accounts/" + readerId + "/status",
                Map.of("version", 3, "enabled", false),
                204);
        assertThat(reader.get("session/me").statusCode()).isEqualTo(401);
        reader.login("team-reader", EMPLOYEE_PASSWORD, 401);
        admin.write("DELETE", "system/accounts/" + readerId + "?version=4", null, 204);
        admin.write("DELETE", "system/roles/TEAM_REVIEW?version=2", null, 204);
    }
}
