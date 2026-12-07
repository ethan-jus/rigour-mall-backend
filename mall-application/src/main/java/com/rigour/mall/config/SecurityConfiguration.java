package com.rigour.mall.config;

import com.rigour.mall.identity.api.StaffPlatform;

import jakarta.servlet.DispatcherType;

import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.http.*;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.userdetails.*;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.*;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;

@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
class SecurityConfiguration {
    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    UserDetailsService users(StaffPlatform staff) {
        return name -> {
            var user = staff.credentials(name);
            if (user == null) throw new UsernameNotFoundException("账号或密码无效");
            return new StaffPrincipal(user);
        };
    }

    @Bean
    ApplicationRunner bootstrapStaff(Environment env, StaffPlatform staff) {
        return args -> {
            if (env.matchesProfiles("local"))
                staff.bootstrap(
                        env.getProperty("mall.dev.username", "developer"),
                        env.getRequiredProperty("mall.dev.password"));
            else if (env.containsProperty("MALL_BOOTSTRAP_USERNAME")
                    && !env.getProperty("MALL_BOOTSTRAP_USERNAME", "").isBlank())
                staff.bootstrap(
                        env.getRequiredProperty("MALL_BOOTSTRAP_USERNAME"),
                        env.getRequiredProperty("MALL_BOOTSTRAP_PASSWORD"));
        };
    }

    @Bean
    SecurityFilterChain security(HttpSecurity http, StaffPlatform staff) throws Exception {
        String session = "/api/admin/v1/session";
        return http.authorizeHttpRequests(
                        auth ->
                                auth.dispatcherTypeMatchers(DispatcherType.ERROR)
                                        .permitAll()
                                        .requestMatchers(
                                                HttpMethod.GET,
                                                "/actuator/health",
                                                "/actuator/health/liveness",
                                                "/actuator/health/readiness",
                                                session + "/csrf",
                                                "/api/mini/v1/support/faqs")
                                        .permitAll()
                                        .requestMatchers(
                                                "/v3/api-docs/**",
                                                "/swagger-ui/**",
                                                "/swagger-ui.html")
                                        .hasAuthority("menus")
                                        .requestMatchers("/api/admin/v1/**")
                                        .authenticated()
                                        .anyRequest()
                                        .denyAll())
                .addFilterBefore(new StaffAccessFilter(staff), AuthorizationFilter.class)
                .requestCache(AbstractHttpConfigurer::disable)
                .exceptionHandling(
                        errors ->
                                errors.authenticationEntryPoint(
                                                new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED))
                                        .accessDeniedHandler(
                                                (req, res, ex) -> {
                                                    var auth =
                                                            org.springframework.security.core
                                                                    .context.SecurityContextHolder
                                                                    .getContext()
                                                                    .getAuthentication();
                                                    if (auth != null
                                                            && auth.getDetails()
                                                                    instanceof
                                                                    StaffPlatform.Access a)
                                                        staff.record(
                                                                new StaffPlatform.Actor(
                                                                        a, req.getRemoteAddr()),
                                                                "访问控制",
                                                                "权限拒绝",
                                                                req.getMethod()
                                                                        + " "
                                                                        + req.getRequestURI(),
                                                                false);
                                                    res.setStatus(403);
                                                }))
                .formLogin(
                        form ->
                                form.loginProcessingUrl(session + "/login")
                                        .successHandler(
                                                (req, res, auth) -> {
                                                    staff.loginResult(
                                                            auth.getName(),
                                                            req.getRemoteAddr(),
                                                            true);
                                                    res.setStatus(204);
                                                })
                                        .failureHandler(
                                                (req, res, ex) -> {
                                                    staff.loginResult(
                                                            req.getParameter("username"),
                                                            req.getRemoteAddr(),
                                                            false);
                                                    res.setStatus(401);
                                                })
                                        .permitAll())
                .logout(
                        logout ->
                                logout.logoutUrl(session + "/logout")
                                        .logoutSuccessHandler(
                                                (req, res, auth) -> {
                                                    if (auth != null) {
                                                        var a = staff.access(auth.getName());
                                                        if (a != null)
                                                            staff.record(
                                                                    new StaffPlatform.Actor(
                                                                            a, req.getRemoteAddr()),
                                                                    "登录安全",
                                                                    "退出系统",
                                                                    "",
                                                                    true);
                                                    }
                                                    res.setStatus(204);
                                                }))
                .build();
    }
}
