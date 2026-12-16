package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

class RedisHealthWorkflowTest extends AdminHttpTestSupport {
    private static final String USERNAME = "mall_health_test";
    private static final String PASSWORD = UUID.randomUUID().toString();

    @Autowired ApplicationContext context;
    @Autowired StringRedisTemplate template;

    @DynamicPropertySource
    static void redisAccount(DynamicPropertyRegistry properties) {
        properties.add("spring.data.redis.username", () -> USERNAME);
        properties.add("spring.data.redis.password", () -> PASSWORD);
    }

    @BeforeAll
    static void provisionRestrictedTestAccount() throws Exception {
        // 仅在本测试类的临时 Redis 实例中创建可读写业务键、无 INFO 权限的商城账号。
        var result = redis.execInContainer("redis-cli", "ACL", "SETUSER", USERNAME,
                "on", ">" + PASSWORD, "~rigour:mall:*", "+@connection", "+get", "+set", "-info");
        assertThat(result.getStdout().trim()).isEqualTo("OK");
    }

    @Test
    void aggregateHealthFollowsBusinessAccountPingWithoutDefaultInfoContributor() throws Exception {
        assertThat(context.containsBean("redisHealthIndicator")).isTrue();
        assertThat(context.containsBean("redisHealthContributor")).isFalse();
        template.opsForValue().set("rigour:mall:test:health", "ready");
        assertHealth(200, "UP");
        var result = redis.execInContainer("redis-cli", "ACL", "SETUSER", USERNAME, "-ping");
        assertThat(result.getStdout().trim()).isEqualTo("OK");
        assertThat(template.opsForValue().get("rigour:mall:test:health")).isEqualTo("ready");
        assertHealth(503, "DOWN");
    }

    private void assertHealth(int code, String status) throws Exception {
        var request = HttpRequest.newBuilder(uri("").resolve("/actuator/health")).GET().build();
        try (var http = HttpClient.newHttpClient()) {
            var response = http.send(request, HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).as(response.body()).isEqualTo(code);
            assertThat(json.readTree(response.body()).get("status").asString()).isEqualTo(status);
        }
    }
}
