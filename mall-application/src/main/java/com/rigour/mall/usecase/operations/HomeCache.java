package com.rigour.mall.usecase.operations;

import com.rigour.mall.operations.api.Announcements.Notice;
import com.rigour.mall.operations.api.Banners.Banner;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@Component
class HomeCache {
    private static final Logger LOG = LoggerFactory.getLogger(HomeCache.class);
    private static final String PREFIX = "rigour:mall:cache:home:v1:";
    static final String BANNERS = PREFIX + "banners";
    static final String NOTICES = PREFIX + "notices";
    private static final String SALES = PREFIX + "sales";
    private static final Duration CANDIDATE_TTL = Duration.ofSeconds(30);
    private static final TypeReference<SalesSnapshot> COUNTS = new TypeReference<>() {};

    private record SalesSnapshot(LocalDateTime expiresAt, Map<String, Long> counts) {
        boolean validAt(LocalDateTime requested) {
            return expiresAt != null && counts != null && requested.isBefore(expiresAt)
                    && LocalDateTime.now(ZoneOffset.UTC).isBefore(expiresAt);
        }
    }

    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final AtomicReference<CompletableFuture<SalesSnapshot>> refreshing = new AtomicReference<>();

    HomeCache(StringRedisTemplate redis, ObjectMapper json) {
        this.redis = redis;
        this.json = json;
    }

    List<Banner> banners(LocalDateTime now, Supplier<List<Banner>> load) {
        return candidates(BANNERS, new TypeReference<List<Banner>>() {}, load).stream()
                .filter(row -> row.endAt().isAfter(now)).toList();
    }

    List<Notice> notices(LocalDateTime now, Supplier<List<Notice>> load) {
        return candidates(NOTICES, new TypeReference<List<Notice>>() {}, load).stream()
                .filter(row -> row.endAt().isAfter(now)).toList();
    }

    Map<String, Long> sales(LocalDateTime started, Supplier<Map<String, Long>> load) {
        // 在发起 Redis 查询前合并同一实例的并发请求，缓存不可用时也只执行一次全量统计。
        var pending = new CompletableFuture<SalesSnapshot>();
        CompletableFuture<SalesSnapshot> current;
        while ((current = refreshing.compareAndExchange(null, pending)) != null) {
            var shared = current.join();
            if (shared.validAt(started)) {
                return shared.counts();
            }
            // 等待期间跨过截止时间，重新竞争下一轮统计，不能复用上一轮结果。
            refreshing.compareAndSet(current, null);
        }
        try {
            var snapshot = read(SALES, COUNTS);
            // Redis 相对 TTL 从写入时算起，序列化和网络耗时不能延长成交数的有效期。
            if (snapshot == null || !snapshot.validAt(started)) {
                snapshot = new SalesSnapshot(started.plusMinutes(5), load.get());
                var remaining = Duration.between(LocalDateTime.now(ZoneOffset.UTC), snapshot.expiresAt());
                write(SALES, snapshot, remaining);
            }
            pending.complete(snapshot);
            return snapshot.counts();
        } catch (RuntimeException | Error ex) {
            pending.completeExceptionally(ex);
            throw ex;
        } finally {
            refreshing.compareAndSet(pending, null);
        }
    }

    private <T> T candidates(String key, TypeReference<T> type, Supplier<T> load) {
        String generation;
        try {
            var values = redis.opsForValue();
            generation = values.get(key);
            if (generation == null) {
                generation = UUID.randomUUID().toString();
                if (!Boolean.TRUE.equals(values.setIfAbsent(key, generation, CANDIDATE_TTL))) {
                    generation = values.get(key);
                }
            }
        } catch (RuntimeException ex) {
            LOG.warn("首页缓存版本读取失败 key={}", key, ex);
            generation = null;
        }
        if (generation == null) {
            return load.get();
        }
        // 先取版本再读库。发布期间仍在执行的旧查询只能回填旧版本，不能覆盖新排期。
        String dataKey = key + ":" + generation;
        T cached = read(dataKey, type);
        if (cached != null) {
            return cached;
        }
        T rows = load.get();
        write(dataKey, rows, CANDIDATE_TTL);
        return rows;
    }

    void invalidateAfterCommit(String key) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    redis.delete(key);
                } catch (RuntimeException ex) {
                    LOG.warn("首页缓存失效失败，等待短期过期 key={}", key, ex);
                }
            }
        });
    }

    private <T> T read(String key, TypeReference<T> type) {
        try {
            String value = redis.opsForValue().get(key);
            return value == null ? null : json.readValue(value, type);
        } catch (RuntimeException ex) {
            LOG.warn("首页缓存读取失败 key={}", key, ex);
            return null;
        }
    }

    private void write(String key, Object data, Duration ttl) {
        if (ttl.toMillis() <= 0) {
            return;
        }
        try {
            redis.opsForValue().setIfAbsent(key, json.writeValueAsString(data), ttl);
        } catch (RuntimeException ex) {
            LOG.warn("首页缓存写入失败 key={}", key, ex);
        }
    }
}
