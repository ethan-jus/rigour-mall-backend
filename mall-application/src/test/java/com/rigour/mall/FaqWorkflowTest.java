package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Testcontainers
@ActiveProfiles("local")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class FaqWorkflowTest {
    @Container
    static final MySQLContainer mysql = new MySQLContainer("mysql:8.4.13.1");

    @Container
    static final GenericContainer<?> redis =
            new GenericContainer<>("redis:8.2.11").withExposedPorts(6379);

    private static final String PASSWORD = UUID.randomUUID().toString();
    private static final String AUTH = "/api/admin/v1/auth";
    private static final String FAQS = "/api/admin/v1/support/faqs";
    private static final String PUBLISHED = "/api/mini/v1/support/faqs";

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", mysql::getJdbcUrl);
        properties.add("spring.datasource.username", mysql::getUsername);
        properties.add("spring.datasource.password", mysql::getPassword);
        properties.add("spring.data.redis.host", redis::getHost);
        properties.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
        properties.add("spring.flyway.enabled", () -> "true");
        properties.add("mall.dev.username", () -> "test");
        properties.add("mall.dev.password", () -> PASSWORD);
    }

    @LocalServerPort int port;
    @Autowired ObjectMapper json;
    private final HttpClient client = HttpClient.newHttpClient();

    @Test
    void staffPublishesAndWithdrawsFaqWithBearerTokenAndVersionChecks() throws Exception {
        var unauth = get(FAQS, null);
        assertThat(unauth.statusCode()).isEqualTo(401);
        assertThat(json.readTree(unauth.body()).get("code").asString()).isEqualTo("UNAUTHENTICATED");
        assertThat(json.readTree(get("/actuator/health", null).body()).get("status").asString())
                .isEqualTo("UP");

        var loginResp = send(
                AUTH + "/login",
                "POST",
                json.writeValueAsString(Map.of("username", "test", "password", PASSWORD)),
                null);
        assertThat(loginResp.statusCode()).as(loginResp.body()).isEqualTo(200);
        JsonNode loginBody = json.readTree(loginResp.body());
        assertThat(loginBody.get("tokenType").asString()).isEqualTo("Bearer");
        String token = loginBody.get("accessToken").asString();
        assertThat(token).isNotBlank();

        String draft = """
                {"question":"什么时候发货？","answer":"请在订单详情查看物流进度。","category":"物流与发货"}
                """;
        assertThat(send(FAQS, "POST", draft, null).statusCode()).isEqualTo(401);
        var badCat = send(FAQS, "POST", draft.replace("物流与发货", "无效分类"), token);
        assertThat(badCat.statusCode()).isEqualTo(400);
        assertThat(json.readTree(badCat.body()).get("code").asString()).isEqualTo("INVALID_PARAMETER");

        var created = send(FAQS, "POST", draft, token);
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        JsonNode entry = json.readTree(created.body());
        assertThat(entry.get("version").asLong()).isEqualTo(1L);
        assertThat(json.readTree(get(FAQS, token).body()).size()).isEqualTo(1);

        JsonNode publicFaq = json.readTree(get(PUBLISHED, null).body()).get(0);
        assertThat(publicFaq.get("question").asString()).isEqualTo("什么时候发货？");
        assertThat(publicFaq.propertyNames()).containsExactlyInAnyOrder("question", "answer", "category");

        String visibility = FAQS + "/" + entry.get("id").asString() + "/visibility";
        String disable = "{\"version\":1,\"enabled\":false}";
        assertThat(send(visibility, "PUT", disable, token).statusCode()).isEqualTo(204);
        var conflict = send(visibility, "PUT", disable, token);
        assertThat(conflict.statusCode()).isEqualTo(409);
        assertThat(json.readTree(conflict.body()).get("code").asString()).isEqualTo("STATE_CONFLICT");
        assertThat(json.readTree(get(PUBLISHED, null).body()).size()).isZero();

        String item = FAQS + "/" + entry.get("id").asString();
        String quick = PUBLISHED + "?shortcutOnly=true";
        assertThat(json.readTree(get(quick, null).body()).size()).isZero();
        String edit = """
                {"question":"新问题","answer":"新回答","category":"其他问题","enabled":true,"shortcut":true,"version":2}
                """;
        var edited = send(item, "PUT", edit, token);
        assertThat(edited.statusCode()).as(edited.body()).isEqualTo(200);
        assertThat(json.readTree(edited.body()).get("version").asLong()).isEqualTo(3L);
        assertThat(json.readTree(get(quick, null).body()).get(0).get("question").asString()).isEqualTo("新问题");
        assertThat(send(item + "?version=2", "DELETE", "", token).statusCode()).isEqualTo(409);
        assertThat(send(item + "?version=3", "DELETE", "", token).statusCode()).isEqualTo(204);
        assertThat(json.readTree(get(FAQS, token).body()).size()).isZero();
        assertThat(json.readTree(get(PUBLISHED, null).body()).size()).isZero();

        assertThat(send(AUTH + "/logout", "POST", "", token).statusCode()).isEqualTo(204);
        var expired = get(FAQS, token);
        assertThat(expired.statusCode()).isEqualTo(401);
        assertThat(json.readTree(expired.body()).get("code").asString()).isEqualTo("TOKEN_EXPIRED");
        assertThat(get(PUBLISHED, null).statusCode()).isEqualTo(200);
    }

    private HttpResponse<String> get(String path, String bearerToken) throws Exception {
        var builder = HttpRequest.newBuilder(uri(path)).GET();
        if (bearerToken != null) {
            builder.header("Authorization", "Bearer " + bearerToken);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> send(String path, String method, String body, String bearerToken)
            throws Exception {
        var builder = HttpRequest.newBuilder(uri(path))
                .header("Content-Type", "application/json")
                .method(method, HttpRequest.BodyPublishers.ofString(body));
        if (bearerToken != null) {
            builder.header("Authorization", "Bearer " + bearerToken);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }
}
