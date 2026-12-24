package com.rigour.mall.config;

import io.swagger.v3.core.util.AnnotationsUtils;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem.HttpMethod;
import io.swagger.v3.oas.models.SpecVersion;
import io.swagger.v3.oas.models.media.Schema;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Properties;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;

/** 给复用的筛选条件和跨模块请求对象补说明，不要求业务模块依赖 Swagger。 */
final class RequestDocumentation {
    private static final Properties LABELS = loadLabels();

    private RequestDocumentation() {}

    private static Properties loadLabels() {
        var resource = new ClassPathResource("openapi/request-fields.properties");
        try {
            return PropertiesLoaderUtils.loadProperties(new EncodedResource(resource, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static void describe(boolean staff, String resource, HttpMethod method, Operation operation) {
        String[] parts = resource.split("/", 3);
        String section = parts.length < 2 ? resource : parts[0] + "/" + parts[1];
        // 主档导出沿用列表的筛选含义。其余参数优先按资源路径区分同名字段。
        String group = LABELS.getProperty((staff ? "route." : "mini.") + section, section);
        String summary = staff ? LABELS.getProperty(method + "." + resource) : null;
        if (summary != null && operation.getSummary() == null) {
            operation.setSummary(summary);
            operation.setTags(List.of(LABELS.getProperty(group + ".tag")));
        }
        // 同一个导入地址有带选项和不带选项两种映射，OpenAPI 每个方法只能描述一次。
        String importTitle = LABELS.getProperty(group + ".importTitle");
        boolean hasOptions = importTitle != null && resource.endsWith("/import") && method == HttpMethod.POST;
        if (hasOptions) {
            operation.setSummary(importTitle);
            operation.setDescription("支持单表 XLSX、XLS 或 UTF-8 CSV，最多 500 行、2 MiB。"
                    + "mode 和 duplicate 必须同时传入或同时省略。"
                    + "省略时按 CREATE + SKIP 处理，只返回新增条数。");
            var ok = operation.getResponses().get("200");
            if (ok != null) ok.setDescription("导入统计，传入选项时返回完整处理结果");
        }
        if (operation.getParameters() != null) {
            for (var param : operation.getParameters()) {
                String key = param.getName();
                if (hasOptions && ("mode".equals(key) || "duplicate".equals(key))) param.setRequired(false);
                if (param.getDescription() != null) continue;
                String label = LABELS.getProperty(group + "." + key, LABELS.getProperty("common." + key));
                if (label != null) param.setDescription(label);
            }
        }
        var body = operation.getRequestBody();
        if (body == null || body.getContent() == null) return;
        var upload = body.getContent().get("multipart/form-data");
        if (upload != null && upload.getSchema() != null) {
            // springdoc 会复用 MultipartFile 模型，各接口的文件说明只写在独立副本上。
            var schema = upload.getSchema();
            var copy = AnnotationsUtils.clone(schema, schema.getSpecVersion() == SpecVersion.V31);
            describeProperties(group, copy);
            upload.setSchema(copy);
        }
    }

    static void describeSchemas(Components components) {
        if (components.getSchemas() == null) return;
        components.getSchemas().forEach(RequestDocumentation::describeProperties);
    }

    private static void describeProperties(String name, Schema<?> schema) {
        if (schema.getProperties() == null) return;
        schema.getProperties().forEach((field, property) -> {
            String label = LABELS.getProperty(name + "." + field);
            if (label == null && name.equals("UpdateCategoryRequest")) {
                label = LABELS.getProperty("CreateCategoryRequest." + field);
            }
            if (label != null && property.getDescription() == null) property.setDescription(label);
        });
    }
}
