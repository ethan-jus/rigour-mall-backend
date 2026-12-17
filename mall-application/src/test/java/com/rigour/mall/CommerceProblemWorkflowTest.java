package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 真实 HTTP 校验文档和过滤器，避免将下载文件、成功对象当作错误详情。 */
class CommerceProblemWorkflowTest extends AdminHttpTestSupport {
    @Test
    void errorsHaveTheirOwnSchemaAndSecurityFailuresCarryRequestTrace() throws Exception {
        var client = HttpClient.newHttpClient();
        var base = "http://127.0.0.1:" + port;
        var response = client.send(HttpRequest.newBuilder(URI.create(base + "/v3/api-docs")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        var docs = json.readTree(response.body());
        var paths = docs.get("paths");
        for (var path : paths.propertyNames()) {
            for (var operation : paths.get(path).values()) {
                var responses = operation.path("responses");
                if (!responses.at("/500/content/application~1problem+json/schema/$ref").asString("")
                        .equals("#/components/schemas/CommerceProblem")) continue;
                assertThat(responses.propertyNames()).as(path).anyMatch(code -> code.startsWith("2"));
                for (var status : responses.propertyNames()) {
                    if (!status.matches("[45][0-9]{2}")) continue;
                    assertThat(responses.get(status).path("content").propertyNames()).as(path).containsExactly("application/problem+json");
                }
            }
        }
        var submit = paths.get("/api/mini/v1/finance/invoices").at("/post/responses");
        assertThat(submit.at("/409/content/application~1problem+json/examples").size()).isGreaterThanOrEqualTo(5);
        assertThat(submit.get("200").toString()).contains("InvoiceMutation");
        for (var path : List.of("/api/admin/v1/catalog/listings", "/api/admin/v1/trade/orders",
                "/api/admin/v1/finance/receivables/export", "/api/mini/v1/trade/orders", "/api/mini/v1/finance/invoices")) {
            var error = client.send(HttpRequest.newBuilder(URI.create(base + path)).build(), HttpResponse.BodyHandlers.ofString());
            assertThat(error.statusCode()).as(path).isEqualTo(401);
            var body = json.readTree(error.body());
            assertThat(body.get("code").asString()).isEqualTo("UNAUTHENTICATED");
            assertThat(body.get("detail").asString()).startsWith("请先登录");
            assertThat(body.get("traceId").asString()).isEqualTo(error.headers().firstValue("X-Trace-Id").orElseThrow());
        }
    }
}
