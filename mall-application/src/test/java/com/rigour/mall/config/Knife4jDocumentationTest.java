package com.rigour.mall.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rigour.mall.identity.api.CheckoutBuyerReads;
import com.rigour.mall.identity.api.StaffPlatform;
import jakarta.servlet.Filter;
import java.util.regex.Pattern;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.webmvc.autoconfigure.WebMvcAutoConfiguration;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class Knife4jDocumentationTest {
    @Configuration(proxyBeanMethods = false)
    @EnableWebSecurity
    static class WebSecurity {}

    private final WebApplicationContextRunner context = new WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(WebMvcAutoConfiguration.class))
            .withUserConfiguration(WebSecurity.class, SecurityConfiguration.class)
            .withBean(RedisTokenService.class, () -> mock(RedisTokenService.class))
            .withBean(StaffPlatform.class, () -> mock(StaffPlatform.class))
            .withBean(CheckoutBuyerReads.class, () -> mock(CheckoutBuyerReads.class));

    @ParameterizedTest
    @ValueSource(strings = {"local", "dev", "prod", "dev,prod", "production", "local,production"})
    void documentationResourcesFollowProfile(String profiles) {
        context.withPropertyValues("spring.profiles.active=" + profiles).run(ctx -> {
            var mvc = MockMvcBuilders.webAppContextSetup(ctx)
                    .addFilters(ctx.getBean("springSecurityFilterChain", Filter.class))
                    .build();
            mvc.perform(get("/webjars/other/app.js")).andExpect(status().isForbidden());
            mvc.perform(post("/doc.html")).andExpect(status().isForbidden());
            if (profiles.contains("prod")) {
                mvc.perform(get("/doc.html")).andExpect(status().isForbidden());
                mvc.perform(get("/v3/api-docs")).andExpect(status().isForbidden());
                mvc.perform(get("/v3/api-docs/swagger-config")).andExpect(status().isForbidden());
                mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isForbidden());
                mvc.perform(get("/v3/api-docs/admin")).andExpect(status().isForbidden());
                mvc.perform(get("/v3/api-docs/mini")).andExpect(status().isForbidden());
                mvc.perform(get("/webjars/knife4j/app.js")).andExpect(status().isForbidden());
                return;
            }
            var html = mvc.perform(get("/doc.html")).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            assertThat(html).contains("<title>Knife4j</title>");
            var assets = Pattern.compile("(?:src|href)=\"\\.(/webjars/knife4j/[^\"]+)\"")
                    .matcher(html).results().map(match -> match.group(1)).distinct().toList();
            assertThat(assets).isNotEmpty();
            for (String asset : assets) {
                mvc.perform(get(asset)).andExpect(status().isOk());
            }
        });
    }
}
