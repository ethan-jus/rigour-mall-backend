package com.rigour.mall.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.health.autoconfigure.contributor.ConditionalOnEnabledHealthIndicator;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 复用商城业务连接检查 Redis。使用约定的 Bean 名，让 Boot 的同步与响应式 INFO 探针同时退让。
 */
@Component("redisHealthIndicator")
@ConditionalOnEnabledHealthIndicator("redis")
public class RedisPingHealthIndicator implements HealthIndicator {
    private static final Logger LOG = LoggerFactory.getLogger(RedisPingHealthIndicator.class);

    private final StringRedisTemplate redis;

    public RedisPingHealthIndicator(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public Health health() {
        try {
            String reply = redis.execute(RedisConnection::ping);
            if ("PONG".equals(reply)) {
                return Health.up().build();
            }
            LOG.warn("Redis 健康检查失败，PING 未返回 PONG");
            return Health.down().withDetail("reason", "PING 未返回 PONG").build();
        } catch (RuntimeException exception) {
            String error = exception.getClass().getSimpleName();
            LOG.warn("Redis 健康检查失败，PING 异常类型={}", error);
            return Health.down().withDetail("error", error).build();
        }
    }
}
