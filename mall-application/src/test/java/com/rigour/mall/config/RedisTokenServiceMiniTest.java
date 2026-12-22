package com.rigour.mall.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

class RedisTokenServiceMiniTest {
    private static final long USER_ID = 921515001L;

    @Test
    @SuppressWarnings("unchecked")
    void issuesTokenWithOpenIdBindingPayloadAndFixedTtl() {
        var redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        var tokens = new RedisTokenService(redis, 12, 7);

        var issued = tokens.issueMiniToken(USER_ID, 3, "wx-app_1", "oOpenId-1");

        assertThat(issued.accessToken()).matches("[A-Za-z0-9_-]{43}");
        assertThat(issued.tokenType()).isEqualTo("Bearer");
        assertThat(issued.expiresInSeconds()).isEqualTo(Duration.ofDays(7).toSeconds());
        var value = ArgumentCaptor.forClass(String.class);
        verify(values).set(org.mockito.ArgumentMatchers.eq(
                "rigour:mall:auth:mini:token:" + issued.accessToken()), value.capture(),
                org.mockito.ArgumentMatchers.eq(Duration.ofDays(7)));
        assertThat(value.getValue()).isEqualTo(USER_ID + "|3|wx-app_1|oOpenId-1");
    }

    @Test
    void rejectsInvalidIssuingParameters() {
        var tokens = new RedisTokenService(mock(StringRedisTemplate.class), 12, 7);
        assertThatThrownBy(() -> tokens.issueMiniToken(0, 1, "wx-app", "openid"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> tokens.issueMiniToken(USER_ID, 0, "wx-app", "openid"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> tokens.issueMiniToken(USER_ID, 1, "wx|app", "openid"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> tokens.issueMiniToken(USER_ID, 1, "wx-app", "open|id"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RedisTokenService(mock(StringRedisTemplate.class), 12, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void resolvesBoundSessionAndRejectsMalformedPayloads() {
        var redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        String token = "x".repeat(43);
        String key = "rigour:mall:auth:mini:token:" + token;
        var tokens = new RedisTokenService(redis, 12, 7);

        when(values.get(key)).thenReturn(USER_ID + "|3|wx-app_1|oOpenId-1");
        assertThat(tokens.resolveMiniToken(token))
                .isEqualTo(new RedisTokenService.MiniTokenSession(USER_ID, 3, "wx-app_1", "oOpenId-1"));

        when(values.get(key)).thenReturn(USER_ID + "|3");
        assertThat(tokens.resolveMiniToken(token))
                .isEqualTo(new RedisTokenService.MiniTokenSession(USER_ID, 3, null, null));

        when(values.get(key)).thenReturn(USER_ID + "|3|wx-app|bad openid");
        assertThat(tokens.resolveMiniToken(token)).isNull();
        when(values.get(key)).thenReturn(USER_ID + "|3|wx-app");
        assertThat(tokens.resolveMiniToken(token)).isNull();
        when(values.get(key)).thenReturn(USER_ID + "|3|wx|app|o");
        assertThat(tokens.resolveMiniToken(token)).isNull();
        when(values.get(key)).thenReturn(USER_ID + "|0|wx-app|openid");
        assertThat(tokens.resolveMiniToken(token)).isNull();
    }
}
