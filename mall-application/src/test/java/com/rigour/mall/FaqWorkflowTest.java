package com.rigour.mall;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@ActiveProfiles("local")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class FaqWorkflowTest {
    @Container static final MySQLContainer mysql = new MySQLContainer("mysql:8.4.13.1");
    @Container static final GenericContainer<?> redis = new GenericContainer<>("redis:8.2.11").withExposedPorts(6379);
    private static final String PASSWORD = UUID.randomUUID().toString();
    private static final String SESSION = "/api/admin/v1/session";
    private static final String FAQS = "/api/admin/v1/support/faqs";
    private static final String PUBLISHED = "/api/mini/v1/support/faqs";

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", mysql::getJdbcUrl);
        properties.add("spring.datasource.username", mysql::getUsername);
        properties.add("spring.datasource.password", mysql::getPassword);
        properties.add("spring.data.redis.host", redis::getHost);
        properties.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
        properties.add("mall.dev.username", () -> "test");
        properties.add("mall.dev.password", () -> PASSWORD);
    }

    @LocalServerPort int port;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    private final HttpClient client = HttpClient.newBuilder()
            .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL)).build();

    @Test
    void staffPublishesAndWithdrawsFaqWithVersionAndSessionChecks() throws Exception {
        assertThat(get(FAQS).statusCode()).isEqualTo(401);
        assertThat(json.readTree(get("/actuator/health").body()).get("status").asString()).isEqualTo("UP");
        String credentials = "username=test&password=" + PASSWORD;
        assertThat(send(SESSION + "/login", "POST", "application/x-www-form-urlencoded", credentials, null)
                .statusCode()).isEqualTo(403);
        assertThat(send(SESSION + "/login", "POST", "application/x-www-form-urlencoded", credentials, csrf())
                .statusCode()).isEqualTo(204);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SPRING_SESSION WHERE PRINCIPAL_NAME = 'test'",
                Integer.class)).isEqualTo(1);

        JsonNode token = csrf();
        String draft = """
                {"question":"什么时候发货？","answer":"请在订单详情查看物流进度。","category":"物流与发货"}
                """;
        assertThat(send(FAQS, "POST", "application/json", draft, null).statusCode()).isEqualTo(403);
        assertThat(send(FAQS, "POST", "application/json", draft.replace("物流与发货", "无效分类"), token)
                .statusCode()).isEqualTo(400);
        var created = send(FAQS, "POST", "application/json", draft, token);
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        JsonNode entry = json.readTree(created.body());
        assertThat(entry.get("version").asLong()).isEqualTo(1L);
        assertThat(json.readTree(get(FAQS).body()).size()).isEqualTo(1);
        JsonNode publicFaq = json.readTree(get(PUBLISHED).body()).get(0);
        assertThat(publicFaq.get("question").asString()).isEqualTo("什么时候发货？");
        assertThat(publicFaq.propertyNames()).containsExactlyInAnyOrder("question", "answer", "category");

        String visibility = FAQS + "/" + entry.get("id").asString() + "/visibility";
        String disable = "{\"version\":1,\"enabled\":false}";
        assertThat(send(visibility, "PUT", "application/json", disable, token).statusCode()).isEqualTo(204);
        assertThat(send(visibility, "PUT", "application/json", disable, token).statusCode()).isEqualTo(409);
        assertThat(json.readTree(get(PUBLISHED).body()).size()).isZero();
        assertThat(send(SESSION + "/logout", "POST", "text/plain", "", token).statusCode()).isEqualTo(204);
        assertThat(get(FAQS).statusCode()).isEqualTo(401);
        assertThat(get(PUBLISHED).statusCode()).isEqualTo(200);
    }

    private JsonNode csrf() throws Exception {
        return json.readTree(get(SESSION + "/csrf").body());
    }

    private HttpResponse<String> get(String path) throws Exception {
        return client.send(HttpRequest.newBuilder(uri(path)).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> send(String path, String method, String contentType, String body, JsonNode csrf)
            throws Exception {
        var request = HttpRequest.newBuilder(uri(path)).header("Content-Type", contentType)
                .method(method, HttpRequest.BodyPublishers.ofString(body));
        if (csrf != null) {
            request.header(csrf.get("headerName").asString(), csrf.get("token").asString());
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }
}
