package com.rigour.mall.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.PathItem.HttpMethod;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import java.util.List;
import java.util.Set;
import org.springdoc.core.customizers.GlobalOpenApiCustomizer;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 两个客户端各自发现、授权。原始汇总文档仍包含第三方回调。 */
@Configuration(proxyBeanMethods = false)
class MallApiDocumentation implements GlobalOpenApiCustomizer {
    private static final String ADMIN = "/api/admin/v1/";
    private static final String MINI = "/api/mini/v1/";
    private static final String STAFF_TOKEN = "adminBearer";
    private static final String MEMBER_TOKEN = "miniBearer";

    // 对应 SecurityConfiguration 的免登录读取接口。仅匹配实际 HTTP 方法和完整路径。
    private static final Set<String> PUBLIC_MINI_READS = Set.of(
            "support/faqs", "home/banners", "home/banners/{id}", "home/notices", "home/notices/{id}",
            "home/hot-products", "catalog/categories", "catalog/products", "catalog/products/{saleProductNo}");

    @Bean
    GroupedOpenApi adminApi(CommerceProblemDocumentation errors) {
        return GroupedOpenApi.builder().group("admin").displayName("管理后台")
                .pathsToMatch(ADMIN + "**").addOpenApiCustomizer(errors).build();
    }

    @Bean
    GroupedOpenApi miniApi(CommerceProblemDocumentation errors) {
        return GroupedOpenApi.builder().group("mini").displayName("小程序")
                .pathsToMatch(MINI + "**").addOpenApiCustomizer(errors).build();
    }

    @Override
    public void customise(OpenAPI api) {
        boolean admin = api.getPaths().keySet().stream().anyMatch(path -> path.startsWith(ADMIN));
        boolean mini = api.getPaths().keySet().stream().anyMatch(path -> path.startsWith(MINI));
        String client = admin && mini ? "接口文档" : admin ? "管理后台" : "小程序";
        api.getInfo().title("瑞盖体育商城 · " + client).version("v1");
        // springdoc 会把已有的类级 @SecurityScheme 注入所有分组。
        var components = api.getComponents();
        if (admin) {
            components.addSecuritySchemes(STAFF_TOKEN, bearer("员工", ADMIN + "auth/login"));
        }
        if (mini) {
            components.addSecuritySchemes(MEMBER_TOKEN, bearer("小程序会员", MINI + "auth/wechat"));
        } else if (components.getSecuritySchemes() != null) {
            components.getSecuritySchemes().remove(MEMBER_TOKEN);
        }
        api.getPaths().forEach((path, item) -> {
            if (!path.startsWith(ADMIN) && !path.startsWith(MINI)) return;
            boolean staff = path.startsWith(ADMIN);
            String resource = path.substring((staff ? ADMIN : MINI).length());
            item.readOperationsMap().forEach((method, operation) -> {
                boolean anonymous = method == HttpMethod.POST && resource.equals(staff ? "auth/login" : "auth/wechat")
                        || !staff && method == HttpMethod.GET && PUBLIC_MINI_READS.contains(resource);
                operation.setSecurity(anonymous ? List.of()
                        : List.of(new SecurityRequirement().addList(staff ? STAFF_TOKEN : MEMBER_TOKEN)));
                RequestDocumentation.describe(staff, resource, method, operation);
            });
        });
        RequestDocumentation.describeSchemas(components);
    }

    private static SecurityScheme bearer(String account, String login) {
        return new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer")
                .description(account + "令牌。调用 POST " + login
                        + " 获取 accessToken。Knife4j 的「在线调试 → Headers → Auth」填写 `Bearer <accessToken>`，"
                        + "Swagger UI 的 Authorize 只填写 accessToken。");
    }
}
