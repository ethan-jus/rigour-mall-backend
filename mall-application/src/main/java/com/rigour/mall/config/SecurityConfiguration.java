package com.rigour.mall.config;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;

@Configuration(proxyBeanMethods = false)
class SecurityConfiguration {
    @Bean
    UserDetailsService users(Environment environment) {
        var users = new InMemoryUserDetailsManager();
        if (environment.matchesProfiles("local")) {
            String password = environment.getRequiredProperty("mall.dev.password");
            if (password.isBlank()) {
                throw new IllegalStateException("本地开发账号需要设置 MALL_DEV_PASSWORD");
            }
            String encoded = PasswordEncoderFactories.createDelegatingPasswordEncoder().encode(password);
            users.createUser(User.withUsername("developer").password(encoded).authorities("support:manage").build());
        }
        return users;
    }

    @Bean
    SecurityFilterChain security(HttpSecurity http) throws Exception {
        String session = "/api/admin/v1/session";
        return http.authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/liveness",
                                "/actuator/health/readiness", session + "/csrf",
                                "/api/mini/v1/support/faqs").permitAll()
                        .requestMatchers("/api/admin/v1/support/**", "/v3/api-docs/**", "/swagger-ui/**",
                                "/swagger-ui.html").hasAuthority("support:manage")
                        .anyRequest().denyAll())
                .requestCache(AbstractHttpConfigurer::disable)
                .exceptionHandling(errors -> errors.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .formLogin(form -> form.loginProcessingUrl(session + "/login")
                        .successHandler((req, res, auth) -> res.setStatus(HttpServletResponse.SC_NO_CONTENT))
                        .failureHandler((req, res, error) -> res.setStatus(HttpServletResponse.SC_UNAUTHORIZED))
                        .permitAll())
                .logout(logout -> logout.logoutUrl(session + "/logout")
                        .logoutSuccessHandler((req, res, auth) -> res.setStatus(HttpServletResponse.SC_NO_CONTENT)))
                .build();
    }
}
