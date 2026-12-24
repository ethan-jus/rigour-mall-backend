package com.rigour.mall.config;

import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.identity.api.CheckoutBuyerReads;
import com.rigour.mall.identity.api.StaffPlatform;
import jakarta.servlet.DispatcherType;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;

/**
 * 多端隔离安全配置（符合 docs/development/api.md）：
 * 1. 管理端链 (/api/admin/v1/**)：无状态 JSON 登录 + Redis Bearer Token；
 * 2. 小程序端链 (/api/mini/v1/**)：无状态公开白名单 + 独立小程序 Bearer Token；
 * 3. 第三方回调链 (/api/callback/v1/**)：无状态免登录，由各渠道独立验签与 Inbox 去重；
 * 4. 平台健康检查与 OpenAPI 文档链。
 */
@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
public class SecurityConfiguration {
    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    ApplicationRunner bootstrapStaff(Environment env, StaffPlatform staff) {
        return args -> {
            if (env.matchesProfiles("local")) {
                staff.bootstrap(
                        env.getProperty("mall.dev.username", "developer"),
                        env.getRequiredProperty("mall.dev.password"));
            } else if (env.containsProperty("MALL_BOOTSTRAP_USERNAME")
                    && !env.getProperty("MALL_BOOTSTRAP_USERNAME", "").isBlank()) {
                staff.bootstrap(
                        env.getRequiredProperty("MALL_BOOTSTRAP_USERNAME"),
                        env.getRequiredProperty("MALL_BOOTSTRAP_PASSWORD"));
            }
        };
    }

    @Bean
    @Order(1)
    SecurityFilterChain adminSecurityChain(
            HttpSecurity http, RedisTokenService tokenService, StaffPlatform staff)
            throws Exception {
        return http.securityMatcher("/api/admin/v1/**")
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(
                        auth -> auth.requestMatchers(HttpMethod.POST, "/api/admin/v1/auth/login")
                                .permitAll()
                                .anyRequest()
                                .authenticated())
                .addFilterBefore(
                        new AdminBearerTokenFilter(tokenService, staff),
                        UsernamePasswordAuthenticationFilter.class)
                .exceptionHandling(
                        errors -> errors.authenticationEntryPoint(
                                        (req, res, ex) -> AdminBearerTokenFilter.writeProblem(
                                                res, 401, ErrorCode.UNAUTHENTICATED.name(), "请先登录后台系统"))
                                .accessDeniedHandler(
                                        (req, res, ex) -> {
                                            var auth = SecurityContextHolder.getContext().getAuthentication();
                                            if (auth != null
                                                    && auth.getDetails() instanceof StaffPlatform.Access access) {
                                                staff.record(
                                                        new StaffPlatform.Actor(access, req.getRemoteAddr()),
                                                        "访问控制",
                                                        "权限拒绝",
                                                        req.getMethod() + " " + req.getRequestURI(),
                                                        false);
                                            }
                                            AdminBearerTokenFilter.writeProblem(
                                                    res, 403, ErrorCode.FORBIDDEN.name(), "无权执行此操作");
                                        }))
                .build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain miniSecurityChain(HttpSecurity http, RedisTokenService tokens, CheckoutBuyerReads buyers)
            throws Exception {
        var paths = PathPatternRequestMatcher.withDefaults();
        var publicRequests = new OrRequestMatcher(
                paths.matcher(HttpMethod.POST, "/api/mini/v1/auth/wechat"),
                paths.matcher(HttpMethod.GET, "/api/mini/v1/support/faqs"),
                paths.matcher(HttpMethod.GET, "/api/mini/v1/home/banners"),
                paths.matcher(HttpMethod.GET, "/api/mini/v1/home/banners/{id}"),
                paths.matcher(HttpMethod.GET, "/api/mini/v1/home/notices"),
                paths.matcher(HttpMethod.GET, "/api/mini/v1/home/notices/{id}"),
                paths.matcher(HttpMethod.GET, "/api/mini/v1/home/hot-products"),
                paths.matcher(HttpMethod.GET, "/api/mini/v1/catalog/categories"),
                paths.matcher(HttpMethod.GET, "/api/mini/v1/catalog/products"),
                paths.matcher(HttpMethod.GET, "/api/mini/v1/catalog/products/{saleProductNo}"));
        return http.securityMatcher("/api/mini/v1/**")
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(
                        auth -> auth.requestMatchers(publicRequests)
                                .permitAll()
                                .anyRequest()
                                .hasAuthority(MiniBearerTokenFilter.MEMBER_AUTHORITY))
                .addFilterBefore(
                        new MiniBearerTokenFilter(tokens, buyers, publicRequests),
                        UsernamePasswordAuthenticationFilter.class)
                .exceptionHandling(
                        errors -> errors.authenticationEntryPoint(
                                (req, res, ex) -> AdminBearerTokenFilter.writeProblem(
                                        res, 401, ErrorCode.UNAUTHENTICATED.name(), "请先登录小程序")))
                .build();
    }

    @Bean
    @Order(3)
    SecurityFilterChain callbackSecurityChain(HttpSecurity http) throws Exception {
        return http.securityMatcher("/api/callback/v1/**")
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .build();
    }

    @Bean
    @Order(4)
    SecurityFilterChain platformSecurityChain(HttpSecurity http, Environment env) throws Exception {
        return http.csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> {
                    auth.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                            .requestMatchers(HttpMethod.GET, "/actuator/health",
                                    "/actuator/health/liveness", "/actuator/health/readiness").permitAll();
                    if (!env.matchesProfiles("prod | production")) {
                        auth.requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll();
                    }
                    if (env.matchesProfiles("(local | dev) & !prod & !production")) {
                        auth.requestMatchers(HttpMethod.GET, "/doc.html", "/webjars/knife4j/**").permitAll()
                                .requestMatchers(HttpMethod.HEAD, "/doc.html", "/webjars/knife4j/**").permitAll();
                    }
                    auth.anyRequest().denyAll();
                })
                .build();
    }
}
