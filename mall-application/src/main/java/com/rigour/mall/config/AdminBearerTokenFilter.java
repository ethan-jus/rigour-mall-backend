package com.rigour.mall.config;

import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.identity.api.StaffPlatform;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 管理端无状态 Bearer Token 鉴权过滤器：
 * 1. 从 Authorization: Bearer &lt;token&gt; 解析 Redis 会话；
 * 2. 核对账号有效状态与 credentialVersion，停用/改密后下次请求立即失效并删除旧 Token；
 * 3. 装载当前有效操作权限与数据范围上下文至 SecurityContext 与 request 属性。
 */
public final class AdminBearerTokenFilter extends OncePerRequestFilter {
    private static final String BEARER_PREFIX = "Bearer ";

    private final RedisTokenService tokenService;
    private final StaffPlatform staff;

    public AdminBearerTokenFilter(RedisTokenService tokenService, StaffPlatform staff) {
        this.tokenService = tokenService;
        this.staff = staff;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest req) {
        return "POST".equalsIgnoreCase(req.getMethod())
                && "/api/admin/v1/auth/login".equals(req.getRequestURI());
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws IOException, ServletException {
        String header = req.getHeader(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.startsWith(BEARER_PREFIX)) {
            chain.doFilter(req, res);
            return;
        }
        String token = header.substring(BEARER_PREFIX.length()).trim();
        RedisTokenService.AdminTokenSession session = tokenService.resolveAdminToken(token);
        if (session == null) {
            writeProblem(res, 401, ErrorCode.TOKEN_EXPIRED.name(), "登录已失效，请重新登录");
            return;
        }
        StaffPlatform.Access access = staff.access(session.username());
        if (access == null || session.credentialVersion() != access.epoch()) {
            tokenService.revokeAdminToken(token);
            SecurityContextHolder.clearContext();
            writeProblem(res, 401, ErrorCode.TOKEN_EXPIRED.name(), "账号状态或密码已变更，请重新登录");
            return;
        }
        var authorities = access.permissions().keySet().stream()
                .map(SimpleGrantedAuthority::new)
                .toList();
        var auth = UsernamePasswordAuthenticationToken.authenticated(session.username(), null, authorities);
        auth.setDetails(access);
        req.setAttribute("actor", new StaffPlatform.Actor(access, req.getRemoteAddr()));
        req.setAttribute("adminToken", token);
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(auth);
        SecurityContextHolder.setContext(context);
        chain.doFilter(req, res);
    }

    static void writeProblem(HttpServletResponse res, int status, String code, String detail)
            throws IOException {
        String title = status == 401 ? "Unauthorized" : "Forbidden";
        var body = new LinkedHashMap<String, Object>();
        body.put("title", title);
        body.put("status", status);
        body.put("detail", detail);
        body.put("code", code);
        // 鉴权在控制器之前结束，复用业务日志过滤器生成的追踪编号。
        String traceId = res.getHeader("X-Trace-Id");
        if (traceId != null) body.put("traceId", traceId);
        res.setStatus(status);
        res.setCharacterEncoding(StandardCharsets.UTF_8.name());
        res.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        res.getWriter().write(JsonMapper.shared().writeValueAsString(body));
    }
}
