package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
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

@Testcontainers
@ActiveProfiles("local")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Sql("/supply-fixtures.sql")
public abstract class AdminHttpTestSupport {
    @Container static final MySQLContainer mysql = new MySQLContainer("mysql:8.4.13.1");
    @Container static final GenericContainer<?> redis =
            new GenericContainer<>("redis:8.2.11").withExposedPorts(6379);

    protected static final String BOOTSTRAP = UUID.randomUUID().toString();
    protected static final String EMPLOYEE_PASSWORD = "T8" + UUID.randomUUID().toString().substring(0, 12);
    @LocalServerPort int port;
    @Autowired protected ObjectMapper json;
    @Autowired protected JdbcTemplate jdbc;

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

    protected class Browser {
        private final HttpClient http = HttpClient.newHttpClient();
        private String token;

        HttpResponse<String> send(String path, String method, Object body) throws Exception {
            var request = HttpRequest.newBuilder(uri(path)).header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(body == null ? "" : json.writeValueAsString(body)));
            if (token != null) {
                request.header("Authorization", "Bearer " + token);
            }
            return http.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        }

        HttpResponse<String> get(String path) throws Exception {
            return send(path, "GET", null);
        }

        HttpResponse<byte[]> download(String path) throws Exception {
            var request = HttpRequest.newBuilder(uri(path)).GET();
            if (token != null) {
                request.header("Authorization", "Bearer " + token);
            }
            return http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
        }

        JsonNode write(String method, String path, Object body, int expected) throws Exception {
            var response = send(path, method, body);
            assertThat(response.statusCode()).as(method + " " + path + " " + response.body()).isEqualTo(expected);
            return response.body().isBlank() ? null : json.readTree(response.body());
        }

        JsonNode read(String path) throws Exception {
            return write("GET", path, null, 200);
        }

        void login(String username, String password, int expected) throws Exception {
            var result = write("POST", "auth/login", Map.of("username", username, "password", password), expected);
            if (expected == 200) {
                token = result.get("accessToken").asString();
            }
        }
    }

    protected URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + "/api/admin/v1/" + path);
    }

    protected Map<String, String> grant(String code, String scope) {
        return Map.of("code", code, "scope", scope);
    }

    protected Map<String, Object> account(String username, long unit, String code) {
        return Map.of("username", username, "name", username, "password", EMPLOYEE_PASSWORD,
                "roles", List.of(code), "units", List.of(unit));
    }

    static Map<String, Object> warehouseForm(String name) {
        return Map.ofEntries(Map.entry("name", name), Map.entry("warehouseType", "REGIONAL"),
                Map.entry("ownerName", "测试负责人"), Map.entry("contactPhone", "010-00000000"),
                Map.entry("provinceCode", "410000"), Map.entry("cityCode", "410300"),
                Map.entry("districtCode", "410311"), Map.entry("address", "验证路1号"),
                Map.entry("full", false), Map.entry("status", "ENABLED"), Map.entry("coverageMode", "CUSTOM"),
                Map.entry("coverageCodes", List.of("410000", "410300", "420100")));
    }

    JsonNode warehouse(Browser admin, String name) throws Exception {
        var result = admin.write("POST", "supply/warehouses", warehouseForm(name), 201);
        return admin.read("supply/warehouses/by-unit/" + result.get("iamUnitId").asString());
    }
}
