package com.rigour.mall;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** 通过真实 MySQL、Redis 和 HTTP 校验订单运营配置的授权、版本保护及回滚。 */
class OrderSettingsWorkflowTest extends AdminHttpTestSupport {
    private static final String SETTINGS = "credit/account-rules";
    private static final String TEMPLATES = "contract/templates";

    private static Map<String, Object> mode(String code, String name, int days, boolean enabled, boolean preferred) {
        return Map.of("termCode", code, "name", name, "days", days, "enabled", enabled, "preferred", preferred);
    }

    @Test
    void paymentModesRetireWithoutReusingContractsAndRiskCannotChangeTerms() throws Exception {
        var client = new Browser();
        assertThat(client.get(SETTINGS).statusCode()).isEqualTo(401);
        client.login("developer", BOOTSTRAP, 200);
        var response = client.get(SETTINGS);
        assertThat(response.headers().firstValue("X-Trace-Id")).isPresent();
        var settings = json.readTree(response.body());
        assertThat(settings.get("modes").size()).isEqualTo(4);
        long version = settings.get("version").asLong();
        var cash = mode("CASH", "现金即时支付", 0, true, true);
        var cod = mode("COD", "货到付款", 7, true, false);
        var net15 = mode("NET15", "15天账期", 15, true, false);
        var net30 = mode("NET30", "30天账期", 30, true, false);
        var seven = Map.of("name", "七天", "days", 7, "enabled", false, "preferred", false);
        for (var invalid : List.of(List.of(cash,net15),List.of(cash,cod,seven,seven),
                List.of(cash,cod,mode("NET15","15天账期",14,true,false)),
                List.of(cash,mode("COD","货到付款",31,true,false)),
                List.of(cash,mode("COD","货到付款",1,true,true)))) {
            var issue = client.write("PUT", SETTINGS, Map.of("version", version, "modes", invalid), 400);
            assertThat(issue.at("/errors/0/field").asString()).startsWith("modes");
            assertThat(issue.get("detail").asString()).isNotBlank().isEqualTo(issue.at("/errors/0/message").asString());
        }
        assertThat(client.read(SETTINGS)).isEqualTo(settings);
        var cashSecondary = mode("CASH", "现金即时支付", 0, true, false);
        var draft = Map.of("name","七天","days",7,"enabled",true,"preferred",true);
        var body = Map.of("version", version, "modes", List.of(cashSecondary,cod,net15,net30,draft));
        var saved = client.write("PUT", SETTINGS, body, 200);
        String code = saved.at("/modes/2/termCode").asString();
        assertThat(code).startsWith("ZQ");
        var template = saved.at("/modes/2/templateCode").asString();
        assertThat(saved.at("/modes/2/enabled").asBoolean()).isTrue();
        assertThat(saved.get("defaultTermCode").asString()).isEqualTo(code);
        assertThat(saved.get("contractReadyTerms").valueStream().map(v -> v.asString()).toList()).doesNotContain(code);
        assertThat(client.read(SETTINGS)).isEqualTo(saved);
        var disabled = List.of(cash,cod,net15,net30,mode(code, "七天", 7, false, false));
        client.write("PUT", SETTINGS, Map.of("version", ++version, "modes", disabled), 200);
        var makeDefault = List.of(cashSecondary,cod,net15,net30,mode(code, "七天", 7, true, true));
        var activate = Map.of("version", ++version, "modes", makeDefault);
        String versions = TEMPLATES + "/" + template + "/versions";
        var pending = client.write("POST", versions, Map.of("version",1,"content","账期 {{账期天数}} 天"),200);
        saved = client.write("PUT", SETTINGS, activate, 200);
        assertThat(saved.get("contractReadyTerms").valueStream().map(v -> v.asString()).toList()).doesNotContain(code);
        client.write("PUT", SETTINGS, activate, 409);
        assertThat(client.read(SETTINGS)).isEqualTo(saved);
        String versionId = pending.at("/candidate/versionId").asString();
        var confirmed = Instant.parse(pending.at("/candidate/confirmedAt").asString());
        var created = jdbc.queryForObject("SELECT created_at FROM contract_template_version WHERE id=?",
                LocalDateTime.class, versionId);
        assertThat(confirmed).isEqualTo(created.toInstant(ZoneOffset.UTC));
        assertThat(pending.at("/candidate/activatedAt").isNull()).isTrue();
        var published = client.write("POST", versions + "/" + versionId + "/publication", Map.of("version",2),200);
        assertThat(Instant.parse(published.at("/active/confirmedAt").asString())).isEqualTo(confirmed);
        assertThat(Instant.parse(published.at("/active/activatedAt").asString())).isAfterOrEqualTo(confirmed);
        assertThat(client.read(SETTINGS).get("contractReadyTerms").valueStream().map(v -> v.asString()).toList())
                .contains(saved.at("/modes/2/termCode").asString());
        saved = client.read(SETTINGS);
        assertThat(saved.get("version").asLong()).isEqualTo(version + 1);
        assertThat(saved.at("/modes/2/enabled").asBoolean()).isTrue();
        assertThat(saved.get("defaultTermCode")).isEqualTo(saved.at("/modes/2/termCode"));
        assertThat(client.read(TEMPLATES + "/" + template).get("readOnly").asBoolean()).isFalse();
        client.write("PUT", SETTINGS, body, 409);
        String risk = SETTINGS + "/risk";
        var issue = client.write("PUT", risk, Map.of("version",version+1,"basis","AGING","basisConfirmed",true,
                "stageOneDays",60,"stageTwoDays",60),400);
        assertThat(issue.at("/errors/0/field").asString()).isEqualTo("stageTwoDays");
        assertThat(issue.get("detail").asString()).contains("大于第一阶段");
        var revised = client.write("PUT", risk, Map.of("version",version+1,"basis","AGING","basisConfirmed",true,
                "stageOneDays",35,"stageTwoDays",61),200);
        assertThat(revised.get("modes")).isEqualTo(saved.get("modes"));
        var removed = client.write("PUT", SETTINGS, Map.of("version",version+2,"modes",List.of(cash,cod,net15,net30)),200);
        assertThat(removed.at("/risk/basis").asString()).isEqualTo("AGING");
        assertThat(client.read(TEMPLATES + "/" + template).get("readOnly").asBoolean()).isTrue();
        client.write("POST", TEMPLATES + "/" + template + "/versions",Map.of("version",1,"content","退役不可写"),409);
        var rebuilt = client.write("PUT", SETTINGS, Map.of("version", removed.get("version").asLong(),
                "modes", List.of(cash,cod,net15,net30,seven)), 200);
        var replacement = rebuilt.at("/modes/2/templateCode").asString();
        assertThat(replacement).isNotBlank().isNotEqualTo(template);
        assertThat(client.read(TEMPLATES + "/" + replacement).get("active").isNull()).isTrue();
        assertThat(client.read(TEMPLATES + "/" + template).at("/active/content").asString())
                .isEqualTo("账期 {{账期天数}} 天");
    }

    @Test
    void neverOverwritesAnOlderContract() throws Exception {
        var client = new Browser();
        client.login("developer", BOOTSTRAP, 200);
        String template = TEMPLATES + "/CT-15";
        String versions = template + "/versions";
        String original = "合同编号 {{合同编号}}，订单 {{订单编号}}，金额 {{应付金额}} 元。";
        var first = Map.of("version", 1, "content", original);
        var variable = client.write("POST", versions, Map.of("version", 1, "content", "{{未知变量}}"), 400);
        assertThat(variable.at("/errors/0/field").asString()).isEqualTo("content");
        assertThat(variable.get("detail").asString()).contains("变量").doesNotContain("未知变量");
        for (String name : List.of("　 ", "供货方\n甲方", "乙".repeat(201))) {
            var invalid = client.write("POST", versions, Map.of("version", 1, "content", original, "sellerName", name), 400);
            assertThat(invalid.at("/errors/0/field").asString()).isEqualTo("sellerName");
        }
        var draft = client.write("POST", versions, first, 200);
        assertThat(draft.at("/candidate/sellerName").asString()).isEqualTo("瑞盖体育商城");
        assertThat(draft.get("active").isNull()).isTrue();
        var versionId = draft.at("/candidate/versionId").asString();
        String path = versions + "/" + versionId;
        client.write("POST", versions, first, 409);
        client.write("POST", TEMPLATES + "/CT-30/versions/" + versionId + "/publication", Map.of("version", 1), 409);
        assertThat(client.read(TEMPLATES + "/CT-30").get("version").asInt()).isEqualTo(1);
        var activated = client.write("POST", path + "/publication", Map.of("version", 2), 200);
        assertThat(activated.at("/active/content").asString()).isEqualTo(original);
        client.write("POST", path + "/publication", Map.of("version", 3), 409);
        var next = client.write("POST", versions, Map.of("version", 3, "content", original, "sellerName", " 新版供货方 "), 200);
        assertThat(next.at("/active/sellerName").asString()).isEqualTo("瑞盖体育商城");
        assertThat(next.at("/candidate/sellerName").asString()).isEqualTo("新版供货方");
        client.write("POST", versions, Map.of("version", 4, "content", original, "sellerName", "新版供货方"), 409);
        assertThat(next.at("/active/content").asString()).isEqualTo(original);
        String nextId = next.at("/candidate/versionId").asString();
        client.write("POST", versions + "/" + nextId + "/publication", Map.of("version", 4), 200);
        assertThat(client.read(path).get("status").asString()).isEqualTo("RETIRED");
        assertThat(client.read(path).get("sellerName").asString()).isEqualTo("瑞盖体育商城");
        assertThat(client.read(template).at("/active/sellerName").asString()).isEqualTo("新版供货方");
        assertThat(client.read(path).get("content").asString()).isEqualTo(original);
        assertThat(client.read(template).at("/active/versionNo").asInt()).isEqualTo(2);
        var future = client.write("POST", versions, Map.of("version", 5, "content", "实签 {{签收时间}}"), 200);
        assertThat(future.at("/candidate/sellerName").asString()).isEqualTo("新版供货方");
        client.write("POST", versions + "/" + future.at("/candidate/versionId").asString() + "/publication",
                Map.of("version", 6), 400);
        assertThat(client.read(template).at("/active/versionNo").asInt()).isEqualTo(2);
        String reference = "trade/orders/DD404/contract/template-reference";
        var viewer = new Browser();
        viewer.write("GET", reference, null, 401);
        client.write("POST", "system/roles", Map.of("code", "ORDER_READER", "name", "仅查订单",
                "enabled", true, "grants", List.of(grant("orders", "ALL"))), 201);
        client.write("POST", "system/accounts", account("order-reader", 1, "ORDER_READER"), 201);
        viewer.login("order-reader", EMPLOYEE_PASSWORD, 200);
        viewer.write("GET", reference, null, 403);
        assertThat(client.get(reference).statusCode()).isEqualTo(404);
        assertThat(client.get("trade/orders/DD404/contract").statusCode()).isEqualTo(404);
        for (String code : List.of("CT-COD", "CT-30")) {
            String create = TEMPLATES + "/" + code + "/versions";
            var candidate = client.write("POST", create, Map.of("version", 1, "content", "账期 {{账期天数}} 天"), 200);
            client.write("POST", create + "/" + candidate.at("/candidate/versionId").asString() + "/publication",
                    Map.of("version", 2), 200);
        }
        // 隔离数据库时钟回拨时，先核实三个已发布版本都到了生效时刻，再对配置接口做一次断言。
        await().pollDelay(Duration.ZERO).atMost(Duration.ofSeconds(2)).untilAsserted(() ->
                assertThat(jdbc.queryForList("""
                        SELECT template_code FROM contract_template_version
                        WHERE template_code IN ('CT-15','CT-COD','CT-30') AND status='ACTIVE'
                          AND deleted=0 AND activated_at <= UTC_TIMESTAMP(6)
                        """, String.class)).containsExactlyInAnyOrder("CT-15", "CT-COD", "CT-30"));
        var configured = client.read(SETTINGS);
        assertThat(configured.get("contractReadyTerms").valueStream().map(v -> v.asString()).toList())
                .contains("COD", "NET15", "NET30");
        verifyConcurrentRevisions(client);
    }

    /** 两位操作员基于同一主档版本确认。新草稿只替换待生效版，发布后原生效版仍可查。 */
    private void verifyConcurrentRevisions(Browser first) throws Exception {
        first.write("POST", "system/roles", Map.of("code", "TEMPLATE_EDITOR", "name", "合同配置复核",
                "enabled", true, "grants", List.of(grant("orders", "ALL"), grant("orders.contractTemplates", "ALL"))), 201);
        first.write("POST", "system/accounts", account("template-editor", 1, "TEMPLATE_EDITOR"), 201);
        var second = new Browser();
        second.login("template-editor", EMPLOYEE_PASSWORD, 200);
        String path = TEMPLATES + "/CT-15";
        String versions = path + "/versions";
        var before = first.read(path);
        int version = before.get("version").asInt();
        assertThat(second.read(path).get("version").asInt()).isEqualTo(version);
        race(() -> first.send(versions, "POST", Map.of("version", version, "content", "修订甲")).statusCode(),
                () -> second.send(versions, "POST", Map.of("version", version, "content", "修订乙")).statusCode());
        var saved = first.read(path);
        assertThat(saved.get("version").asInt()).isEqualTo(version + 1);
        assertThat(saved.at("/active/versionId")).isEqualTo(before.at("/active/versionId"));
        assertThat(saved.at("/candidate/content").asString()).isIn("修订甲", "修订乙");
        assertThat(templateStates()).containsExactly("RETIRED", "ACTIVE", "RETIRED", "DRAFT");
        var retired = versions + "/" + before.at("/candidate/versionId").asString();
        assertThat(first.read(retired).path("status").asString()).isEqualTo("RETIRED");
        var publish = versions + "/" + saved.at("/candidate/versionId").asString() + "/publication";
        first.write("POST", retired + "/publication", Map.of("version", version + 1), 409);
        assertThat(first.read(path)).isEqualTo(saved);
        race(() -> first.send(publish, "POST", Map.of("version", version + 1)).statusCode(),
                () -> second.send(publish, "POST", Map.of("version", version + 1)).statusCode());
        second.write("POST", publish, Map.of("version", version + 1), 409);
        assertThat(templateStates()).containsExactly("RETIRED", "RETIRED", "RETIRED", "ACTIVE");
        var historical = first.read(versions + "/" + before.at("/active/versionId").asString());
        assertThat(historical.path("content")).isEqualTo(before.at("/active/content"));
        String text = "合同 A&B\n<b>条款</b> {{订单编号}} {{账期天数}}";
        String full = text + "文".repeat(50000 - text.length());
        for (String invalid : List.of("  ", full + "文", "{{订单编号")) {
            first.write("POST", versions, Map.of("version", version + 2, "content", invalid), 400);
        }
        var max = first.write("POST", versions, Map.of("version", version + 2, "content", full), 200);
        assertThat(max.at("/candidate/content").asString()).isEqualTo(full);
        var target = versions + "/" + max.at("/candidate/versionId").asString() + "/publication";
        var other = first.read(TEMPLATES + "/CT-30");
        race(() -> first.send(target, "POST", Map.of("version", version + 3)).statusCode(),
                () -> second.send(versions, "POST", Map.of("version", version + 3, "content", "交错确认")).statusCode());
        var result = first.read(path);
        assertThat(result.get("version").asInt()).isEqualTo(version + 4);
        assertThat(first.read(TEMPLATES + "/CT-30")).isEqualTo(other);
        assertThat(templateStates()).containsOnlyOnce("ACTIVE");
        if (result.get("candidate").isNull()) {
            assertThat(result.at("/active/content").asString()).isEqualTo(full);
            assertThat(templateStates()).doesNotContain("DRAFT");
        } else {
            assertThat(result.at("/active/versionId")).isEqualTo(max.at("/active/versionId"));
            assertThat(result.at("/candidate/content").asString()).isEqualTo("交错确认");
            assertThat(templateStates()).containsOnlyOnce("DRAFT");
        }
    }

    /** 每次仅允许一个写请求成功，失败方必须重新读版本。 */
    private static void race(Callable<Integer> one, Callable<Integer> two) throws Exception {
        var start = new CyclicBarrier(2);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var left = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return one.call();
            });
            var right = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return two.call();
            });
            assertThat(List.of(left.get(15, TimeUnit.SECONDS), right.get(15, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(200, 409);
        }
    }

    private List<String> templateStates() {
        return jdbc.queryForList("""
                SELECT status FROM contract_template_version
                WHERE template_code='CT-15' AND deleted=0 ORDER BY version_no
                """, String.class);
    }
}
