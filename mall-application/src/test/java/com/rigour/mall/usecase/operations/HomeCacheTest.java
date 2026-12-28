package com.rigour.mall.usecase.operations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.rigour.mall.operations.api.Announcements.Notice;
import com.rigour.mall.operations.api.Announcements.Status;
import com.rigour.mall.operations.api.Banners.Banner;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.ObjectMapper;

class HomeCacheTest {
    private final Map<String, String> data = new HashMap<>();
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final HomeCache cache = new HomeCache(redis, new ObjectMapper());
    private final LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
    private final Notice notice = new Notice(1, "公告", null, now, now.plusMinutes(1),
            true, Status.PUBLISHED, now, 1, now, 2L);
    private Duration ttl;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(anyString())).thenAnswer(call -> data.get(call.getArgument(0)));
        when(values.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenAnswer(call -> {
            ttl = call.getArgument(2);
            return data.putIfAbsent(call.getArgument(0), call.getArgument(1)) == null;
        });
        when(redis.delete(anyString())).thenAnswer(call -> data.remove(call.getArgument(0)) != null);
    }

    @Test
    void salesShareCountsAndIncludeQueryTimeInFiveMinuteLimit() {
        var counts = Map.of("a", 2L);
        cache.sales(now.minusMinutes(1), () -> counts);
        assertThat(ttl).isPositive().isLessThanOrEqualTo(Duration.ofMinutes(4));
        assertThat(cache.sales(now, Map::of)).isEqualTo(counts);
        data.clear();
        cache.sales(now.minusMinutes(5), () -> counts);
        assertThat(data).isEmpty();
    }

    @Test
    void delayedRedisWriteCannotExtendSalesFreshness() {
        cache.sales(now, () -> Map.of("a", 2L));
        // 模拟写入延迟，五分钟后 Redis 仍返回原值。
        var refreshed = cache.sales(now.plusMinutes(5), () -> Map.of("a", 3L));
        assertThat(refreshed).containsEntry("a", 3L);
    }

    @Test
    void cachedCandidatesRespectStartAndEndWithoutReloading() {
        var banner = new Banner(2, "轮播", null, null, "ARTICLE", null, null, now,
                now.plusMinutes(1), 3L, "image", false, true, now, 1, 1, now, 2L, true);
        cache.banners(now.minusSeconds(1), () -> List.of(banner));
        cache.notices(now.minusSeconds(1), () -> List.of(notice));
        assertThat(cache.banners(now, List::of)).containsExactly(banner);
        assertThat(cache.notices(now, List::of)).containsExactly(notice);
        assertThat(cache.notices(now, List::of).getFirst().active(now)).isTrue();
        assertThat(cache.banners(banner.endAt(), () -> List.of(banner))).isEmpty();
        assertThat(cache.notices(notice.endAt(), () -> List.of(notice))).isEmpty();
    }

    @Test
    void commitDuringLoadMakesLateResultUnreachable() {
        TransactionSynchronizationManager.initSynchronization();
        try {
            cache.notices(now, () -> {
                cache.invalidateAfterCommit(HomeCache.NOTICES);
                assertThat(data).containsKey(HomeCache.NOTICES);
                TransactionSynchronizationManager.getSynchronizations()
                        .forEach(TransactionSynchronization::afterCommit);
                return List.of(notice);
            });
            assertThat(cache.notices(now, List::of)).isEmpty();
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void concurrentSalesShareOneScanEvenWhenRedisIsOffline() throws Exception {
        assertThat(concurrentRead(now)).isEqualTo(Map.of("a", 2L));
    }

    @Test
    void followerCannotReuseAnExpiredInFlightScan() throws Exception {
        assertThat(concurrentRead(now.plusMinutes(5))).isEqualTo(Map.of("a", 3L));
    }

    private Map<String, Long> concurrentRead(LocalDateTime requested) throws Exception {
        var entered = new CountDownLatch(1);
        var follower = new AtomicReference<Thread>();
        when(redis.opsForValue()).thenThrow(new RedisConnectionFailureException("offline"));
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = pool.submit(() -> cache.sales(now, () -> {
                entered.countDown();
                org.awaitility.Awaitility.await().atMost(3, TimeUnit.SECONDS)
                        .until(() -> follower.get() != null && follower.get().getState() == Thread.State.WAITING);
                return Map.of("a", 2L);
            }));
            assertThat(entered.await(3, TimeUnit.SECONDS)).isTrue();
            var second = pool.submit(() -> {
                follower.set(Thread.currentThread());
                return cache.sales(requested, () -> Map.of("a", 3L));
            });
            assertThat(first.get()).containsEntry("a", 2L);
            return second.get();
        }
    }

    @Test
    void redisFailureFallsBackWithoutSwallowingSourceErrors() {
        when(redis.opsForValue()).thenThrow(new RedisConnectionFailureException("offline"));
        assertThat(cache.notices(now, () -> List.of(notice))).containsExactly(notice);
        assertThat(cache.sales(now, () -> Map.of("a", 3L))).containsEntry("a", 3L);
        assertThatThrownBy(() -> cache.banners(now, () -> {
            throw new IllegalStateException("source");
        })).isInstanceOf(IllegalStateException.class).hasMessage("source");
    }
}
