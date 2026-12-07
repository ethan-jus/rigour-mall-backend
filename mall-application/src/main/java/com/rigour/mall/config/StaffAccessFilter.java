package com.rigour.mall.config;

import com.rigour.mall.identity.api.StaffPlatform;

import jakarta.servlet.*;
import jakarta.servlet.http.*;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

final class StaffAccessFilter extends OncePerRequestFilter {
    private final StaffPlatform staff;

    StaffAccessFilter(StaffPlatform staff) {
        this.staff = staff;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws IOException, ServletException {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null
                && auth.isAuthenticated()
                && auth instanceof UsernamePasswordAuthenticationToken) {
            var access = staff.access(auth.getName());
            if (!(auth.getPrincipal() instanceof StaffPrincipal user)
                    || access == null
                    || user.credentialVersion() != access.epoch()) {
                var session = req.getSession(false);
                if (session != null) session.invalidate();
                SecurityContextHolder.clearContext();
                res.setStatus(401);
                return;
            }
            var current =
                    UsernamePasswordAuthenticationToken.authenticated(
                            user,
                            null,
                            access.permissions().keySet().stream()
                                    .map(SimpleGrantedAuthority::new)
                                    .toList());
            current.setDetails(access);
            req.setAttribute("actor", new StaffPlatform.Actor(access, req.getRemoteAddr()));
            var context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(current);
            SecurityContextHolder.setContext(context);
        }
        chain.doFilter(req, res);
    }
}
