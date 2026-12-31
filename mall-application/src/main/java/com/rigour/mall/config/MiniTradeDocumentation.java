package com.rigour.mall.config;

import com.rigour.mall.foundation.PageResponse;
import io.swagger.v3.core.util.Json31;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import java.math.BigDecimal;
import java.util.List;
import org.springdoc.core.customizers.GlobalOpenApiCustomizer;
import org.springframework.stereotype.Component;

/** 补全小程序交易接口中由业务层校验、或被 Size 默认下界覆盖的请求约束。 */
@Component
final class MiniTradeDocumentation implements GlobalOpenApiCustomizer {
    private static final String POSITIVE_ID = "^[1-9][0-9]{0,18}$";

    @Override
    public void customise(OpenAPI api) {
        if (api.getComponents() == null || api.getComponents().getSchemas() == null) return;
        var models = api.getComponents().getSchemas();
        // 后台查单和发票也会复用可空枚举，补全 OpenAPI 3.1 的枚举范围。
        nullable(api, "OrderListRow", "displayStatus", "orderStatus");
        nullable(api, "OrderItemView", "itemStatus");
        nullable(api, "OrderOverview", "displayStatus", "orderStatus");
        nullable(api, "OrderInvoice", "businessType", "invoiceType", "documentType");
        // 原件存在不代表本次成功签发临时地址。后台和小程序复用同一文件模型。
        nullable(api, "OrderFileReference", "url");
        if (!models.keySet().containsAll(List.of("CartChanges", "CartEdit", "CheckoutItemRequest",
                "QuoteOrderRequest", "SubmitOrderRequest", "SendOrderApproval", "VerifyOrderApproval",
                "CreditSignature", "RefundRequest"))) return;
        for (var name : List.of("CartChanges", "QuoteOrderRequest", "SubmitOrderRequest")) {
            property(api, name, "items").setMinItems(1);
        }
        for (var name : List.of("SendOrderApproval", "VerifyOrderApproval", "SubmitOrderRequest")) {
            nonBlank(property(api, name, "quoteToken"));
        }
        nonBlank(property(api, "CheckoutItemRequest", "offerId"));
        nonBlank(property(api, "CheckoutItemRequest", "skuCode"));
        nonBlank(property(api, "CreditSignature", "signaturePngBase64"));
        nonBlank(property(api, "QuoteOrderRequest", "promotionSelectionIds").getItems());
        for (var name : List.of("QuoteOrderRequest", "SubmitOrderRequest",
                "VerifyOrderApproval", "CreditSignature")) {
            // Bean Validation 整串匹配，JSON Schema 的 pattern 默认查找子串。
            Schema<?> model = models.get(name);
            for (Schema<?> field : model.getProperties().values()) {
                var regex = field.getPattern();
                if (regex != null && !regex.startsWith("^") && !regex.startsWith("\\")) {
                    field.setPattern("^" + regex + "$");
                }
            }
        }
        // 图片上传返回十进制字符串，JavaScript 转为浮点数可能将相邻两张照片认成同一张。
        var fileIds = property(api, "RefundRequest", "fileIds");
        fileIds.setDescription("原样回传上传接口的文件编号字符串，1 至 10 张，不重复。");
        fileIds.setItems(new StringSchema().pattern(POSITIVE_ID));
        fileIds.setUniqueItems(true);
        nonBlank(property(api, "RefundRequest", "reason"));
        property(api, "CartEdit", "itemId").setPattern(POSITIVE_ID);
        property(api, "CartEdit", "version").setPattern(POSITIVE_ID);
        Schema<?> edit = models.get("CartEdit");
        // 调量与勾选可以同时传，selected=false 也是有效修改。
        edit.setAnyOf(List.of(new ObjectSchema().addRequiredItem("quantity"),
                new ObjectSchema().addRequiredItem("selected")));

        // 个人、未放行、缺少历史凭据以及负责人代查时，真实响应中的空值各有含义。
        nullable(api, "MiniPurchase", "stockQuantity", "headquartersOnly", "cashEstimateWarning");
        if (models.containsKey("OrderApprovalChallenge")) nullable(api, "OrderApprovalChallenge", "ownerName");
        nullable(api, "CartView", "clubId", "cashEstimateWarning");
        nullable(api, "CartItem", "unavailableReason", "productName", "skuSpec", "categoryName", "saleUnitName",
                "quantity", "packQty", "minOrderQuantity", "unitPrice", "lineAmount", "cashUnitPrice", "cashLineAmount");
        nullable(api, "SubmittedOrder", "orderStatus", "displayStatus", "paymentDeadlineAt", "termCode", "contractNo");
        nullable(api, "MiniOrderSummary", "clubCode", "orderStatus", "dueDate", "paymentDeadlineAt",
                "termCode", "creditDays", "creditReleased", "outstandingAmount", "settledAt", "remindDays",
                "remindDate", "pricingVersion", "receivedAmount", "adjustedAmount", "closedAt", "closeReason",
                "paidAt", "completedAt", "creditReminderStatus", "creditDueInDays");
        nullable(api, "MiniOrderDetail", "discountRate", "buyerNote", "invoiceRequestNo", "availableInvoiceAmount",
                "invoiceBlockReason", "refundStatus", "refundingAmount", "refundedAmount");
        nullable(api, "Item", "packQty", "baseUnit", "categoryName", "itemStatus", "warehouseCode");
        nullable(api, "MiniContractItem", "signedAt", "dueDate");
        nullable(api, "MiniOrderContract", "dueDate", "partyAName", "partyBName", "signerName", "signedAt", "sealUrl");
        nullableReference(api, "MiniOrderContract", "sections");
        nullableReference(api, "MiniOrderContract", "contractFile");
        nullable(api, "MiniInvoiceSummary", "invoiceNo", "issuedAt", "clubCode");
        nullable(api, "OrderRefundProgress", "adjustmentAmount", "refundNo", "refundAmount");
        if (models.containsKey("MiniPurchase")) {
            property(api, "MiniPurchase", "cashEstimateWarning").setDescription(
                    "本次数量的参考现金总额折后不足一分时提示，正常为空。可调整数量再询价，最终以预结算为准。");
        }
        if (models.containsKey("MiniOrderSummary")) {
            var days = property(api, "MiniOrderSummary", "remindDays");
            days.setMinimum(BigDecimal.ZERO);
            days.setMaximum(BigDecimal.valueOf(30));
            stringEnum(api, "MiniOrderSummary", "discountSource", List.of("NONE", "CASH_DEFAULT", "SALES_OVERRIDE"));
        }
        if (models.containsKey("MiniContractItem")) {
            stringEnum(api, "MiniContractItem", "status", List.of("ACTIVE", "PENDING_SIGN", "SETTLED", "EXPIRED", "REVIEW"));
        }
        if (models.containsKey("MiniOrderAcceptanceLine")) {
            stringEnum(api, "MiniOrderAcceptanceLine", "itemKind", List.of("SALE", "GIFT"));
            property(api, "MiniOrderAcceptanceLine", "itemId").setPattern(POSITIVE_ID);
        }
        api.getPaths().forEach((path, item) -> {
            if (!path.startsWith("/api/mini/v1/trade/") && !path.startsWith("/api/mini/v1/catalog/")
                    && !path.startsWith("/api/mini/v1/finance/")) return;
            for (var op : item.readOperations()) {
                if (op.getParameters() == null) continue;
                for (var p : op.getParameters()) {
                    if (p.getSchema() == null) continue;
                    // Springdoc 可能复用不同操作的同类型参数，必须先复制再添加本接口约束。
                    Schema<?> local = Json31.mapper().convertValue(p.getSchema(), Schema.class);
                    parameter(op.getOperationId(), p.getName(), local);
                    p.setSchema(local);
                }
            }
        });
    }

    private static void stringEnum(OpenAPI api, String name, String key, List<String> values) {
        Schema<?> model = api.getComponents().getSchemas().get(name);
        var local = Json31.mapper().convertValue(property(api, name, key), Schema.class);
        local.setEnum(values);
        model.getProperties().put(key, local);
    }

    private static Schema<?> property(OpenAPI api, String name, String key) {
        Schema<?> schema = api.getComponents().getSchemas().get(name);
        return schema.getProperties().get(key);
    }

    private static void nullable(OpenAPI api, String model, String... names) {
        Schema<?> schema = api.getComponents().getSchemas().get(model);
        if (schema == null || schema.getProperties() == null) return;
        for (String name : names) {
            var field = schema.getProperties().get(name);
            if (field == null) continue;
            var local = Json31.mapper().convertValue(field, Schema.class);
            if (local.getTypes() == null || local.getTypes().isEmpty()) continue;
            local.addType("null");
            // OpenAPI 3.1 中，枚举与 type 必须同时允许 JSON null。
            if (local.getEnum() != null && !local.getEnum().contains(null)) local.addEnumItemObject(null);
            schema.getProperties().put(name, local);
        }
    }

    /** 3.1 中与 $ref 并列的 type 不能放宽引用约束。仅包装当前字段，保留共享模型原定义。 */
    private static void nullableReference(OpenAPI api, String name, String key) {
        Schema<?> model = api.getComponents().getSchemas().get(name);
        if (model == null || model.getProperties() == null) {
            return;
        }
        var field = model.getProperties().get(key);
        if (field == null || field.get$ref() == null) {
            return;
        }
        var nullable = new Schema<>().description(field.getDescription());
        nullable.addAnyOfItem(new Schema<>().$ref(field.get$ref()));
        var empty = new Schema<>();
        empty.addType("null");
        nullable.addAnyOfItem(empty);
        model.getProperties().put(key, nullable);
    }

    private static void nonBlank(Schema<?> field) {
        field.setMinLength(1);
        field.setPattern("\\S");
    }

    private static void parameter(String operation, String name, Schema<?> field) {
        switch (name) {
            case "page" -> field.setMinimum(BigDecimal.ONE);
            case "size" -> {
                field.setMinimum(BigDecimal.ONE);
                field.setMaximum(BigDecimal.valueOf(PageResponse.MAX_SIZE));
            }
            case "quantity" -> {
                field.setMinimum(BigDecimal.ONE);
                field.setMaximum(BigDecimal.valueOf(1_000_000));
            }
            case "keyword" -> field.setMaxLength(100);
            case "clubCode" -> {
                nonBlank(field);
                field.setMaxLength(64);
            }
            case "categoryCode" -> field.setMaxLength(64);
            case "shipmentNo" -> field.setPattern("^PS[1-9][0-9]{0,18}$");
            case "saleProductNo" -> field.setMaxLength(40);
            case "clubId", "itemId" -> field.setPattern(POSITIVE_ID);
            case "version" -> {
                if ("shopCartRemove".equals(operation)) field.setPattern(POSITIVE_ID);
                else field.setMinimum(BigDecimal.ONE);
            }
            case "Idempotency-Key" -> {
                switch (operation) {
                    case "shopCartAdd", "orderShopCreate", "orderShopSubmissionResult" ->
                            field.setPattern("^[\\x21-\\x2B\\x2D-\\x7E]{1,128}$");
                    case "applyOrderRefund" -> {
                        field.setMinLength(1);
                        field.setPattern("^[!-~]{1,64}$");
                    }
                    case "cancelMiniOrder", "remindMiniOrder", "acceptMiniOrderShipment", "miniInvoiceApply" ->
                            field.setPattern("^[!-~]{1,128}$");
                }
            }
        }
    }
}
