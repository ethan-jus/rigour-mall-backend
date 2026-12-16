package com.rigour.mall;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 通过真实 MySQL、Redis 和 HTTP 校验订单运营配置的授权、版本保护及回滚。 */
class OrderSettingsWorkflowTest extends AdminHttpTestSupport {
    private static final String SETTINGS = "credit/account-rules";
    private static final String TEMPLATES = "contract/templates";

    private static Map<String, Object> boundarySettings(int days, int length, Object ruleB) {
        var tiers = List.of(
                Map.of("name", "正".repeat(length), "min", 20, "max", days, "color", "#2F80ED"),
                Map.of("name", "关注", "min", 8, "max", 20, "color", "#E9B23C"),
                Map.of("name", "预警", "min", 0, "max", 8, "color", "#E8664C"));
        return Map.of("version", 1, "cashDiscount", 8, "accountLimit", 50000, "remindDays", 7,
                "rules", List.of(Map.of("code", "A", "days", days, "tiers", tiers), ruleB));
    }

    @Test
    void updatesBothRulesInOneTransactionAndNeverOverwritesAnOlderContract() throws Exception {
        var client = new Browser();
        assertThat(client.get(SETTINGS).statusCode()).isEqualTo(401);
        client.login("developer", BOOTSTRAP, 200);
        var response = client.get(SETTINGS);
        assertThat(response.headers().firstValue("X-Trace-Id")).isPresent();
        var settings = json.readTree(response.body());
        assertThat(settings.get("rules").size()).isEqualTo(2);
        assertThat(settings.at("/rules/0/termCode").asString()).isEqualTo("APR-30");
        assertThat(settings.at("/rules/1/termCode").asString()).isEqualTo("APR-60");
        var invalid = Map.of("version", 1, "cashDiscount", 8, "accountLimit", 50000, "remindDays", 7,
                "rules", List.of(settings.at("/rules/0"), settings.at("/rules/0")));
        client.write("PUT", SETTINGS, invalid, 400);
        var ruleB = settings.at("/rules/1");
        client.write("PUT", SETTINGS, boundarySettings(365, 41, ruleB), 400);
        client.write("PUT", SETTINGS, boundarySettings(366, 40, ruleB), 400);
        assertThat(client.read(SETTINGS)).isEqualTo(settings);
        var update = boundarySettings(365, 40, ruleB);
        var saved = client.write("PUT", SETTINGS, update, 200);
        assertThat(saved.at("/rules/0/days").asInt()).isEqualTo(365);
        assertThat(saved.at("/rules/0/termCode").asString()).isEqualTo("APR-30");
        assertThat(saved.at("/rules/0/tiers/0/name").asString()).isEqualTo("正".repeat(40));
        assertThat(saved.get("remindDays").asInt()).isEqualTo(7);
        assertThat(saved.get("version").asInt()).isEqualTo(2);
        client.write("PUT", SETTINGS, update, 409);
        assertThat(client.read(SETTINGS)).isEqualTo(saved);

        assertThat(client.read(TEMPLATES).size()).isEqualTo(3);
        String template = TEMPLATES + "/CT-01";
        String versions = template + "/versions";
        String original = "合同编号 {{合同编号}}，订单 {{订单编号}}，金额 {{应付金额}} 元。";
        var first = Map.of("version", 1, "content", original);
        client.write("POST", versions, Map.of("version", 1, "content", "{{未知变量}}"), 400);
        var draft = client.write("POST", versions, first, 200);
        assertThat(draft.get("active").isNull()).isTrue();
        var versionId = draft.at("/candidate/versionId").asString();
        String path = versions + "/" + versionId;
        client.write("POST", versions, first, 409);
        client.write("POST", TEMPLATES + "/CT-02/versions/" + versionId + "/publication", Map.of("version", 1), 409);
        assertThat(client.read(TEMPLATES + "/CT-02").get("version").asInt()).isEqualTo(1);
        var activated = client.write("POST", path + "/publication", Map.of("version", 2), 200);
        assertThat(activated.at("/active/content").asString()).isEqualTo(original);
        client.write("POST", path + "/publication", Map.of("version", 3), 409);
        var next = client.write("POST", versions, Map.of("version", 3, "content", "修订 " + original), 200);
        assertThat(next.at("/active/content").asString()).isEqualTo(original);
        String nextId = next.at("/candidate/versionId").asString();
        client.write("POST", versions + "/" + nextId + "/publication", Map.of("version", 4), 200);
        assertThat(client.read(path).get("status").asString()).isEqualTo("RETIRED");
        assertThat(client.read(path).get("content").asString()).isEqualTo(original);
        assertThat(client.read(template).at("/active/versionNo").asInt()).isEqualTo(2);
        assertThat(client.get("trade/orders/DD404/contract").statusCode()).isEqualTo(404);
    }
}
