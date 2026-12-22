package com.rigour.mall.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.rigour.mall.identity.api.CheckoutBuyer;
import com.rigour.mall.identity.api.CheckoutBuyerReads;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

class MiniBearerTokenSecurityTest {
    private static final String TOKEN = "x".repeat(43);
    private static final long USER_ID = 921515001;
    private static final String QUOTE = "/api/mini/v1/trade/orders/quote";
    private static final String PRODUCTS = "/api/mini/v1/catalog/products";

    private final RedisTokenService tokens = mock(RedisTokenService.class);
    private final CheckoutBuyerReads buyers = mock(CheckoutBuyerReads.class);
    private final MiniBearerTokenFilter filter = new MiniBearerTokenFilter(
            tokens, buyers, PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, PRODUCTS));

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void authenticatesActiveMiniMemberWithCurrentVersion() throws Exception {
        when(tokens.resolveMiniToken(TOKEN)).thenReturn(new RedisTokenService.MiniTokenSession(USER_ID, 2));
        when(buyers.findActiveBuyer(USER_ID)).thenReturn(
                new CheckoutBuyer(USER_ID, "U-TEST-161", "10000000161", LocalDateTime.of(2026, 12, 15, 0, 0), 2));
        var authentication = new AtomicReference<Authentication>();
        var request = new MockHttpServletRequest("POST", QUOTE);
        request.addHeader(HttpHeaders.AUTHORIZATION, "bearer " + TOKEN);
        filter.doFilter(request, new MockHttpServletResponse(),
                (req, res) -> authentication.set(SecurityContextHolder.getContext().getAuthentication()));

        assertThat(authentication.get().getPrincipal()).isEqualTo(new MiniBuyerPrincipal(USER_ID, null, null));
        assertThat(authentication.get().getCredentials()).isNull();
        assertThat(authentication.get().getAuthorities())
                .extracting(authority -> authority.getAuthority()).containsExactly("MINI_MEMBER");
    }

    @Test
    void rejectsStaleMembershipAndRepeatedAuthorization() throws Exception {
        when(tokens.resolveMiniToken(TOKEN)).thenReturn(new RedisTokenService.MiniTokenSession(USER_ID, 2));
        when(buyers.findActiveBuyer(USER_ID)).thenReturn(new CheckoutBuyer(USER_ID, "U-TEST-161", null, null, 3));
        var request = new MockHttpServletRequest("POST", QUOTE);
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN);
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, (req, res) -> {
            throw new AssertionError("过期的会员版本不得请求下单");
        });
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString()).contains("TOKEN_EXPIRED");
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();

        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN);
        response = new MockHttpServletResponse();
        filter.doFilter(request, response, (req, res) -> {
            throw new AssertionError("重复授权请求头不得进入业务");
        });
        assertThat(response.getStatus()).isEqualTo(401);
    }

    @Test
    void keepsPublicProductsUsableWithExpiredHeader() throws Exception {
        var request = new MockHttpServletRequest("GET", PRODUCTS);
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer expired-credential");
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, (req, res) -> response.setStatus(204));

        assertThat(response.getStatus()).isEqualTo(204);
        verifyNoInteractions(tokens, buyers);
    }

    @Test
    @SuppressWarnings("unchecked")
    void resolvesOnlyMiniNamespaceAndRejectsMalformedSession() {
        var redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        String key = "rigour:mall:auth:mini:token:" + TOKEN;
        when(values.get(key)).thenReturn(USER_ID + "|2", USER_ID + "|0", USER_ID + "|9223372036854775808", null);

        var sessions = new RedisTokenService(redis, 12, 7);
        assertThat(sessions.resolveMiniToken(TOKEN)).isEqualTo(new RedisTokenService.MiniTokenSession(USER_ID, 2));
        assertThat(sessions.resolveMiniToken(TOKEN)).isNull();
        assertThat(sessions.resolveMiniToken(TOKEN)).isNull();
        assertThat(sessions.resolveMiniToken(TOKEN)).isNull();
        assertThat(sessions.resolveMiniToken("other=")).isNull();
        org.mockito.Mockito.verify(redis, org.mockito.Mockito.times(4)).opsForValue();
        org.mockito.Mockito.verifyNoMoreInteractions(redis);
    }
}
