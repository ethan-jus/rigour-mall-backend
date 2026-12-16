package com.rigour.mall.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.health.contributor.Status;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

class RedisPingHealthIndicatorTest {
    private final RedisConnectionFactory factory = mock(RedisConnectionFactory.class);
    private final RedisPingHealthIndicator indicator = new RedisPingHealthIndicator(new StringRedisTemplate(factory));

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "OK", "pong"})
    void unexpectedReplyIsDown(String reply) {
        RedisConnection connection = mock(RedisConnection.class);
        when(factory.getConnection()).thenReturn(connection);
        when(connection.ping()).thenReturn(reply);
        assertThat(indicator.health().getStatus()).isEqualTo(Status.DOWN);
    }

    @Test
    void unavailableConnectionIsDownWithoutLeakingConnectionDetails() {
        when(factory.getConnection()).thenThrow(new RedisConnectionFailureException("敏感连接信息"));
        var health = indicator.health();
        assertThat(health.getStatus()).isEqualTo(Status.DOWN);
        assertThat(health.getDetails()).containsOnlyKeys("error").doesNotContainValue("敏感连接信息");
    }
}
