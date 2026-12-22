package com.rigour.mall.config;

import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.identity.api.CheckoutBuyerReads;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 校验私有小程序接口的会员会话与当前会员状态，并将会员主键加入请求安全上下文。
 */
final class MiniBearerTokenFilter extends OncePerRequestFilter {
    static final String MEMBER_AUTHORITY = "MINI_MEMBER";
    private static final String BEARER_PREFIX = "Bearer ";

    private final RedisTokenService tokens;
    private final CheckoutBuyerReads buyers;
    private final RequestMatcher publicRequests;

    MiniBearerTokenFilter(RedisTokenService tokens, CheckoutBuyerReads buyers, RequestMatcher publicRequests) {
        this.tokens = tokens;
        this.buyers = buyers;
        this.publicRequests = publicRequests;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return publicRequests.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        var authorization = request.getHeaders(HttpHeaders.AUTHORIZATION);
        if (!authorization.hasMoreElements()) {
            chain.doFilter(request, response);
            return;
        }
        String header = authorization.nextElement();
        if (authorization.hasMoreElements()
                || !header.regionMatches(true, 0, BEARER_PREFIX, 0, BEARER_PREFIX.length())) {
            reject(response);
            return;
        }

        var session = tokens.resolveMiniToken(header.substring(BEARER_PREFIX.length()));
        var buyer = session == null ? null : buyers.findActiveBuyer(session.userId());
        if (buyer == null || buyer.version() != session.userVersion()) {
            reject(response);
            return;
        }

        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                new MiniBuyerPrincipal(buyer.userId(), session.appId(), session.openId()), null,
                List.of(new SimpleGrantedAuthority(MEMBER_AUTHORITY))));
        SecurityContextHolder.setContext(context);
        chain.doFilter(request, response);
    }

    private static void reject(HttpServletResponse response) throws IOException {
        SecurityContextHolder.clearContext();
        AdminBearerTokenFilter.writeProblem(response, 401, ErrorCode.TOKEN_EXPIRED.name(), "登录已失效，请重新登录小程序");
    }
}
