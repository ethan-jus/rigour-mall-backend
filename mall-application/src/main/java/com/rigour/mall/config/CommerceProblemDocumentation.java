package com.rigour.mall.config;

import com.rigour.mall.usecase.finance.InvoiceBlockReason;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.examples.Example;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import java.util.List;
import java.util.Map;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** 在售、交易、财务接口共用的异常契约。避免文档把业务成功对象或文件流误作错误体。 */
@Component
final class CommerceProblemDocumentation implements OpenApiCustomizer {
    private static final String MODEL = "CommerceProblem";
    private static final String MINI_CATALOG = "/api/mini/v1/catalog/";
    private static final List<String> PREFIXES = List.of(MINI_CATALOG, "/api/mini/v1/trade/", "/api/mini/v1/finance/",
            "/api/admin/v1/finance/", "/api/admin/v1/trade/", "/api/admin/v1/contract/", "/api/admin/v1/credit/",
            "/api/admin/v1/orders/{orderNo}/after-sales", "/api/mini/v1/orders/{orderNo}/after-sales",
            "/api/admin/v1/promotions/", "/api/admin/v1/catalog/listings");
    private static final List<String> OPTIONS = List.of("/api/admin/v1/catalog/listing-images",
            "/api/admin/v1/catalog/products/options", "/api/admin/v1/catalog/products/saleable-options",
            "/api/admin/v1/catalog/categories/options");

    @Override
    public void customise(OpenAPI api) {
        var field = new ObjectSchema();
        field.addProperty("field", new StringSchema().description("字段路径，数组下标从 0 开始"))
                .addProperty("code", new StringSchema().description("字段校验码"))
                .addProperty("message", new StringSchema().description("字段中文提示"));
        field.setRequired(List.of("field", "code", "message"));
        var problem = new ObjectSchema();
        problem.addProperty("title", new StringSchema().description("HTTP 状态标题"))
                .addProperty("status", new IntegerSchema().description("HTTP 状态码"))
                .addProperty("code", new StringSchema().description("供客户端判断的稳定业务编码"))
                .addProperty("reason", new StringSchema().description("可选，业务异常枚举名，供定位原因"))
                .addProperty("reasonCode", new StringSchema().pattern("^[0-9]{8}$")
                        .description("可选，业务异常的八位编号，按字符串读取。缺失时使用 code"))
                .addProperty("detail", new StringSchema().description("面向用户的中文提示，请勿按文案判断业务"))
                .addProperty("traceId", new StringSchema().description("与响应头 X-Trace-Id 一致，供排查日志"))
                .addProperty("errors", new ArraySchema().items(field).description("能定位到具体字段时返回"));
        problem.setRequired(List.of("title", "status", "code", "detail", "traceId"));
        api.getComponents().addSchemas(MODEL, problem);
        api.getPaths().forEach((path, item) -> {
            if (OPTIONS.contains(path) || PREFIXES.stream().anyMatch(path::startsWith)) {
                item.readOperationsMap().forEach((method, op) -> document(path, method, op));
            }
        });
    }

    private static void document(String path, PathItem.HttpMethod method, Operation op) {
        var responses = op.getResponses();
        if (op.getParameters() != null || op.getRequestBody() != null) add(op, "400", "请检查请求字段及格式");
        if (!path.startsWith(MINI_CATALOG)) {
            add(op, "401", "未登录或登录已失效");
            add(op, "403", "没有相应操作权限");
        }
        if (path.contains("{")) add(op, "404", "记录不存在或不在可见范围内");
        if (method != PathItem.HttpMethod.GET) add(op, "409", "记录已变更或业务状态不允许操作");
        if (op.getRequestBody() != null && op.getRequestBody().getContent() != null) {
            add(op, "415", "请求内容类型不受支持");
            if (op.getRequestBody().getContent().containsKey("multipart/form-data")) add(op, "413", "上传文件过大");
        }
        add(op, "500", "系统繁忙，请稍后重试");
        responses.forEach((status, response) -> {
            if (!status.matches("[45][0-9]{2}")) return;
            var type = new MediaType().schema(new Schema<>().$ref("#/components/schemas/" + MODEL));
            response.content(new Content().addMediaType("application/problem+json", type));
            if ("401".equals(status)) {
                example(type, 401, "未登录", "UNAUTHENTICATED",
                        path.startsWith("/api/mini/") ? "请先登录小程序" : "请先登录后台系统");
            } else if ("500".equals(status)) {
                example(type, 500, "系统异常", "INTERNAL_ERROR", "系统繁忙，请稍后重试");
            } else if ("409".equals(status) && "miniInvoiceApply".equals(op.getOperationId())) {
                example(type, 409, "尚未全部签收", "STATE_CONFLICT", InvoiceBlockReason.UNSIGNED);
                example(type, 409, "账期未收齐", "STATE_CONFLICT", InvoiceBlockReason.CREDIT);
                example(type, 409, "现金待确认", "STATE_CONFLICT", InvoiceBlockReason.CASH);
                example(type, 409, "售后处理中", "STATE_CONFLICT", InvoiceBlockReason.AFTER_SALE);
                example(type, 409, "重复申请开票", "STATE_CONFLICT", InvoiceBlockReason.NO_BALANCE);
            } else if ("404".equals(status) && "miniInvoiceOriginal".equals(op.getOperationId())) {
                example(type, 404, "无可见申请", "NOT_FOUND", "开票申请不存在或无权查看");
            }
        });
    }

    private static void add(Operation op, String status, String description) {
        op.getResponses().putIfAbsent(status, new ApiResponse().description(description));
    }

    private static void example(MediaType type, int status, String name, String code, String detail) {
        type.addExamples(name, new Example().summary(name).value(Map.of("title", HttpStatus.valueOf(status).getReasonPhrase(),
                "status", status, "code", code, "detail", detail, "traceId", "00000000-0000-4000-8000-000000000001")));
    }
}
