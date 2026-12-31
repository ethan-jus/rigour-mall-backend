package com.rigour.mall.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springdoc.core.configuration.SpringDocConfiguration;
import org.springdoc.core.configuration.SpringDocSecurityConfiguration;
import org.springdoc.core.properties.SpringDocConfigProperties;
import org.springdoc.core.properties.SwaggerUiConfigProperties;
import org.springdoc.core.properties.SwaggerUiOAuthProperties;
import org.springdoc.webmvc.core.configuration.MultipleOpenApiSupportConfiguration;
import org.springdoc.webmvc.core.configuration.SpringDocWebMvcConfiguration;
import org.springdoc.webmvc.ui.SwaggerConfig;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.webmvc.autoconfigure.WebMvcAutoConfiguration;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 使用真实控制器签名生成分组与汇总文档，不连接数据库或启动 HTTP 服务。 */
class MallApiDocumentationTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Set<String> PUBLIC_MINI = Set.of("post auth/wechat",
            "get support/faqs", "get home/banners", "get home/banners/{id}", "get home/notices",
            "get home/notices/{id}", "get home/hot-products", "get catalog/categories",
            "get catalog/products", "get catalog/products/{saleProductNo}");

    @Test
    void clientsDiscoverTheirOwnAuthenticatedOperationsAndDocumentedInputs() {
        var runner = new WebApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(WebMvcAutoConfiguration.class, JacksonAutoConfiguration.class,
                        SpringDocConfiguration.class, SpringDocConfigProperties.class, SpringDocSecurityConfiguration.class,
                        SpringDocWebMvcConfiguration.class, MultipleOpenApiSupportConfiguration.class,
                        SwaggerConfig.class, SwaggerUiConfigProperties.class, SwaggerUiOAuthProperties.class))
                .withUserConfiguration(MallApiDocumentation.class, CommerceProblemDocumentation.class,
                        MiniTradeDocumentation.class);
        var scan = new ClassPathScanningCandidateComponentProvider(false);
        scan.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        for (var candidate : scan.findCandidateComponents("com.rigour.mall.web")) {
            runner = controller(runner, candidate.getBeanClassName());
        }
        runner.run(ctx -> {
            var mvc = MockMvcBuilders.webAppContextSetup(ctx).build();
            var urls = docs(mvc, "/swagger-config").path("urls");
            assertThat(urls.size()).isEqualTo(2);
            var discovered = new HashSet<String>();
            for (var group : urls) {
                String url = group.path("url").asString();
                discovered.add(url);
                assertThat(group.path("name").asString()).isEqualTo(url.endsWith("/admin") ? "管理后台" : "小程序");
            }
            assertThat(discovered).containsExactlyInAnyOrder("/v3/api-docs/admin", "/v3/api-docs/mini");
            var all = docs(mvc, "");
            var admin = docs(mvc, "/admin");
            var mini = docs(mvc, "/mini");
            verifyGroup(all, admin, "admin");
            verifyGroup(all, mini, "mini");
            for (var spec : new JsonNode[]{admin, all}) {
                assertThat(spec.at("/components/schemas/OrderAdjustmentResult/properties/discountSource/description")
                        .asString()).contains("舍入为零");
                var reopen = spec.path("paths").path("/api/admin/v1/finance/invoices/reversals/{redNo}/reopen")
                        .path("post");
                assertThat(reopen.path("parameters").toString())
                        .contains("restoreRequestNo", "restoreVersion", "restoreAmount");
                assertThat(reopen.at("/responses/409/description").asString())
                        .contains("撤销版本", "可开净额", "刷新红冲记录");
                assertThat(spec.at("/components/schemas/InvoiceRedView/properties/reopenedVersion")
                        .path("description").asString()).contains("恢复");
                var transit = spec.at("/components/schemas/InventoryView/properties/purchaseTransit");
                assertThat(transit.path("description").asString()).contains("含拒收");
                assertThat(transit.path("items").has("$ref")).isTrue();
                var batches = spec.path("paths").path("/api/admin/v1/arrivals/batches").path("get");
                assertThat(batches.path("responses").has("200")).isTrue();
                assertThat(batches.path("parameters").toString()).contains("PENDING", "COMPLETED");
                var batch = spec.at("/components/schemas/ArrivalBatch/properties");
                assertThat(batch.path("deliveryId").path("type").asString()).isEqualTo("string");
                assertThat(batch.path("pendingQty").path("description").asString()).contains("合格和拒收", "在途");
            }
            for (var spec : new JsonNode[]{all, mini}) {
                var addresses = spec.path("paths").path("/api/mini/v1/addresses");
                assertThat(addresses.path("post").path("responses").has("201")).isTrue();
                var address = spec.path("paths").path("/api/mini/v1/addresses/{addressId}");
                assertThat(address.path("patch").path("responses").has("409")).isTrue();
                assertThat(address.path("delete").path("responses").has("204")).isTrue();
                assertThat(spec.at("/components/schemas/MiniOrderAddressOption/properties").propertyNames())
                        .contains("addressId", "isDefault", "source", "editable", "version");
                assertThat(spec.at("/components/schemas/ChangePersonalAddress/required").toString())
                        .isEqualTo("[\"version\"]");
                var profile = spec.path("paths").path("/api/mini/v1/profile");
                assertThat(profile.path("get").path("responses").has("200")).isTrue();
                assertThat(profile.path("patch").path("responses").has("204")).isTrue();
                assertThat(spec.path("paths").path("/api/mini/v1/profile/avatar").path("post")
                        .at("/requestBody/content").has("multipart/form-data")).isTrue();
                assertThat(spec.at("/components/schemas/ProfileChanges/properties").propertyNames())
                        .containsExactlyInAnyOrder("displayName", "bio", "gender", "birthday",
                                "province", "city", "district", "primaryClubId");
            }
            var renewals = mini.path("paths").path("/api/mini/v1/hawk/renewal-orders");
            assertThat(renewals.path("post").path("requestBody").path("required").asBoolean()).isTrue();
            assertThat(renewals.has("get")).isTrue();
            assertThat(admin.path("paths").has("/api/admin/v1/hawk/renewal-orders")).isTrue();
            assertThat(mini.at("/components/schemas/HawkQuoteRequest/properties/deviceIds/maxItems").asInt())
                    .isEqualTo(100);
            assertThat(mini.at("/components/schemas/HawkRenewalPayment/properties").has("package")).isTrue();
            for (var spec : List.of(admin, all)) {
                assertThat(spec.at("/components/schemas/CashOrderRulePage/properties/activeCount/description").asString())
                        .contains("所有页", "已启用", "不按有效期过滤");
                assertThat(spec.path("paths").path("/api/admin/v1/trade/order-cash-discount-rules")
                        .path("get").path("description").asString()).contains("enabled", "销售改价另行校验有效期");
            }
            assertThat(admin.path("paths").path("/api/admin/v1/trade/orders/{orderNo}/price-adjustments")
                    .path("post").path("description").asString()).contains("严格降价", "恢复首次确认金额");
            assertThat(mini.path("paths").path("/api/mini/v1/trade/orders/{orderNo}/payments")
                    .path("post").path("description").asString()).contains("pricingVersion", "重新确认");
            String push = "/api/callback/v1/kuaidi100/tracking";
            assertThat(all.path("paths").has(push)).isTrue();
            assertThat(admin.path("paths").has(push) || mini.path("paths").has(push)).isFalse();
            String logisticsPath = "/api/admin/v1/logistics/{kind}/{no}";
            assertThat(admin.path("paths").has(logisticsPath)).isTrue();
            for (var spec : new JsonNode[]{all, admin}) {
                assertThat(spec.path("paths").path(logisticsPath).path("post").has("requestBody")).isTrue();
                assertThat(spec.path("components").path("schemas").path("PhoneCorrection")
                        .path("properties").path("phoneTail").path("pattern").asString()).isEqualTo("^[0-9]{4}$");
            }
            assertThat(mini.path("paths").has("/api/mini/v1/trade/orders/{orderNo}/logistics/{shipmentNo}")).isTrue();
            assertThat(mini.path("paths").has("/api/mini/v1/orders/{orderNo}/after-sales/{no}/logistics")).isTrue();
            for (var spec : new JsonNode[]{all, admin, mini}) {
                var form = spec.path("components").path("schemas").path("AfterSaleReturn");
                assertThat(form.path("properties").path("phoneTail").path("pattern").asString())
                        .isEqualTo("[0-9]{4}");
                assertThat(form.path("required").toString()).doesNotContain("phoneTail");
            }
            for (var spec : new JsonNode[]{all, admin, mini}) {
                assertThat(spec.path("components").path("schemas").path("TrackingNode")
                        .path("properties").path("context").path("description").asString()).contains("其他手机号保留前三位和后四位，中间四位以星号遮蔽");
            }
            String repayment = "/paths/~1api~1mini~1v1~1trade~1orders~1{orderNo}~1repayments/post";
            for (var spec : new JsonNode[]{all, mini}) {
                assertThat(spec.at(repayment + "/summary").asString()).isEqualTo("发起账期订单微信还款");
                assertThat(spec.at(repayment + "/responses/409").isObject()).isTrue();
                assertThat(spec.at(repayment + "/requestBody/required").asBoolean()).isTrue();
                assertThat(spec.at("/paths/~1api~1mini~1v1~1trade~1order-approvals~1send/post/responses/502/description")
                        .asString()).contains("71000260", "短信日上限", "未发送");
                assertThat(spec.at("/components/schemas/CreditSignature/properties/signaturePngBase64/description")
                        .asString()).contains("单帧 PNG", "支持不同画布", "2 MiB", "16777216", "短边至少 1 点");
            }
            for (var spec : new JsonNode[]{all, mini}) {
                assertThat(spec.at("/components/schemas/MiniCreditNotice/properties/remindNode/description").asString())
                        .contains("正整数倍", "0 天不提醒");
            }
            for (var spec : new JsonNode[]{all, mini}) {
                var models = spec.at("/components/schemas");
                var contract = models.at("/MiniOrderContract/properties");
                assertThat(contract.at("/contractFile/anyOf/0/$ref").asString()).isEqualTo("#/components/schemas/OrderFileReference");
                assertThat(contract.at("/sections/anyOf/0/$ref").asString()).isEqualTo("#/components/schemas/ContractSections");
                for (String key : List.of("sections", "contractFile")) {
                    assertThat(contract.at("/" + key + "/anyOf/1/type").asString()).isEqualTo("null");
                }
                for (String key : List.of("signedAt", "dueDate", "partyAName", "partyBName", "signerName", "sealUrl")) {
                    assertThat(contract.at("/" + key + "/type").toString()).as(key).contains("null", "string");
                }
                assertThat(models.at("/OrderFileReference/properties/url/type").toString()).contains("null", "string");
                var reminder = models.at("/MiniOrderSummary/properties/creditReminderStatus");
                assertThat(reminder.path("type").toString()).contains("null", "string");
                assertThat(reminder.path("enum").toString()).contains("null", "OVERDUE");
                assertThat(models.at("/MiniOrderSummary/properties/creditDueInDays/type").toString()).contains("null", "integer");
            }
            assertThat(admin.at(repayment).isMissingNode()).isTrue();
            for (String model : List.of("MiniContractItem", "MiniOrderContract", "OrderContractDetail")) {
                var group = model.equals("OrderContractDetail") ? admin : mini;
                for (var spec : new JsonNode[]{all, group}) {
                    var fields = spec.at("/components/schemas/" + model + "/properties");
                    assertThat(fields.has("amount")).isTrue();
                    assertThat(fields.has("creditLimit") || fields.has("occupiedAmount") || fields.has("usedAmount")).isFalse();
                }
            }
            for (String model : List.of("CreditContractPreview", "MiniOrderContract", "OrderContractDetail")) {
                var group = model.equals("OrderContractDetail") ? admin : mini;
                for (var spec : new JsonNode[]{all, group}) {
                    var fields = spec.at("/components/schemas/" + model + "/properties");
                    assertThat(fields.has("sections") && fields.has("content")).isTrue();
                    assertThat(spec.at("/components/schemas/ContractSections/properties").propertyNames())
                            .containsExactlyInAnyOrder("signingInfo", "terms", "transactionDetails");
                }
            }
            assertThat(mini.at("/components/schemas/MiniCreditOptions/properties").has("items")).isTrue();
            assertThat(admin.at("/components/schemas/AccountSettings/properties").has("remindDays")).isTrue();
            assertThat(admin.at("/components/schemas/AccountSettings/properties").has("accountLimit")).isFalse();
            for (String key : List.of("availableAmount", "creditLimit", "usedAmount", "frozenAmount")) {
                assertThat(mini.at("/components/schemas/MiniCreditOptions/properties").has(key)).isFalse();
            }

            for (String model : List.of("CartChanges", "QuoteOrderRequest", "SubmitOrderRequest")) {
                String limit = "/components/schemas/" + model + "/properties/items/minItems";
                assertThat(mini.at(limit).asInt()).isEqualTo(1);
                assertThat(mini.at(limit)).isEqualTo(all.at(limit));
            }
            String statuses = "/components/schemas/OrderListRow/properties/displayStatus/enum";
            assertThat(admin.at(statuses).isArray()).isTrue();
            assertThat(admin.at(statuses)).isEqualTo(all.at(statuses));
            for (var spec : new JsonNode[]{all, admin}) {
                var receipt = spec.at("/components/schemas/FulfillmentTask/properties/tradeReceiptStatus");
                assertThat(receipt.path("enum").toString()).contains("ACCEPTED", "EXCEPTION");
                assertThat(receipt.path("description").asString()).contains("空值不代表待签收");
                var taskLine = spec.at("/components/schemas/FulfillmentTaskLine/properties");
                assertThat(taskLine.at("/shippedQty/description").asString()).contains("累计实发");
                assertThat(taskLine.at("/batchShippedQty/description").asString()).contains("本批实发", "待核实");
                for (String endpoint : List.of("status-events", "renewals", "players")) {
                    var responses = spec.path("paths").path("/api/admin/v1/hawk/" + endpoint).path("get").path("responses");
                    assertThat(responses.has("200")).isTrue();
                    assertThat(responses.has("404")).isTrue();
                }
                assertThat(spec.at("/components/schemas/StatusEvent/properties/source/description").asString())
                        .contains("TIMEOUT");
                verifyFile(spec, "master-data/clubs/import", "俱乐部模板");
                verifyFile(spec, "master-data/products/import", "商品模板");
                verifyFile(spec, "master-data/categories/import", "品类模板");
                verifyFile(spec, "master-data/suppliers/import", "统一社会信用代码");
                verifyFile(spec, "master-media/public-image", "公开图片");
                verifyFile(spec, "master-media/club-license", "俱乐部营业执照");
                verifyFile(spec, "master-media/supplier-cert", "供应商资质");
            }
            for (var spec : List.of(all, admin)) {
                assertThat(spec.at("/components/schemas/ConfirmTemplateRequest/properties/sellerName/maxLength").asInt()).isEqualTo(200);
                assertThat(spec.at("/components/schemas/TemplateEdition/properties").has("sellerName")).isTrue();
            }
            assertThat(admin.at("/components/schemas/SupplierImportReport/properties").has("updated")).isTrue();
            assertThat(admin.at("/components/schemas/CatalogImportReport/properties").propertyNames())
                    .containsExactlyInAnyOrder("created", "skipped");
            assertThat(all.at("/components/securitySchemes").propertyNames())
                    .containsExactlyInAnyOrder("adminBearer", "miniBearer");
            for (String callback : List.of("payments", "refunds")) {
                assertThat(all.path("paths").has("/api/callback/v1/wechatpay/" + callback)).isTrue();
            }
            for (String path : all.path("paths").propertyNames()) {
                assertThat(path).as("接口应归入对应客户端或第三方回调")
                        .matches("/api/(admin|mini|callback)/v1/.+");
            }
            assertThat(admin.at("/components/schemas/StaffTicketAction/properties").propertyNames())
                    .containsExactlyInAnyOrder("version", "text", "agentId");
            assertThat(mini.at("/components/schemas/CustomerTicketAction/properties").propertyNames())
                    .containsExactlyInAnyOrder("version", "text", "resolved");
            assertThat(admin.at("/components/schemas/ProductStatusUpdate/properties").has("masterStatus")).isTrue();
            assertThat(admin.at("/components/schemas/UpdateStatusRequest/properties").propertyNames())
                    .containsExactlyInAnyOrder("version", "enabled");
        });
    }

    private static void verifyFile(JsonNode doc, String resource, String expected) {
        var op = doc.path("paths").path("/api/admin/v1/" + resource).path("post");
        var file = op.at("/requestBody/content/multipart~1form-data/schema/properties/file");
        assertThat(file.path("description").asString("")).as(resource).contains(expected);
        assertThat(file.path("format").asString("")).isEqualTo("binary");
        if (resource.endsWith("/import") && !resource.equals("master-data/clubs/import")) {
            assertThat(op.path("parameters").size()).isEqualTo(2);
            for (var option : op.path("parameters")) assertThat(option.path("required").asBoolean()).isFalse();
        }
    }

    private static JsonNode docs(MockMvc mvc, String suffix) throws Exception {
        return JSON.readTree(mvc.perform(get("/v3/api-docs" + suffix)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray());
    }

    private static void verifyGroup(JsonNode all, JsonNode doc, String client) {
        String prefix = "/api/" + client + "/v1/";
        String scheme = client + "Bearer";
        var schemes = doc.at("/components/securitySchemes");
        assertThat(schemes.propertyNames()).containsExactly(scheme);
        assertThat(schemes.path(scheme).path("type").asString()).isEqualTo("http");
        assertThat(schemes.path(scheme).path("scheme").asString()).isEqualTo("bearer");
        assertThat(doc.at("/components/schemas").has("CommerceProblem")).isTrue();
        var paths = doc.path("paths");
        assertThat(paths.propertyNames()).isNotEmpty().containsExactlyInAnyOrderElementsOf(
                all.path("paths").propertyNames().stream().filter(path -> path.startsWith(prefix)).toList());
        var checked = new HashSet<String>();
        paths.properties().forEach(entry -> {
            String resource = entry.getKey().substring(prefix.length());
            var original = all.path("paths").path(entry.getKey());
            assertThat(entry.getValue().propertyNames()).containsExactlyInAnyOrderElementsOf(original.propertyNames());
            entry.getValue().properties().forEach(method -> {
                var op = method.getValue();
                var security = op.path("security");
                String key = method.getKey() + " " + resource;
                assertThat(security).as(key).isEqualTo(original.path(method.getKey()).path("security"));
                if (client.equals("mini") ? PUBLIC_MINI.contains(key) : key.equals("post auth/login")) {
                    assertThat(security.size()).as(key).isZero();
                } else {
                    assertThat(security.size()).as(key).isOne();
                    assertThat(security.path(0).propertyNames()).as(key).containsExactly(scheme);
                }
                assertThat(op.path("summary")).as(key).isEqualTo(original.path(method.getKey()).path("summary"));
                chinese(op.path("summary"), key);
                chinese(op.path("tags").path(0), key);
                for (var param : op.path("parameters")) {
                    assertThat(param.path("name").asString()).as(key).doesNotStartWith("TIME.");
                    chinese(param.path("description"), key + " " + param.path("name"));
                }
                for (var media : op.at("/requestBody/content")) {
                    checkFields(doc, media.path("schema"), checked, key);
                }
            });
        });
    }

    private static void checkFields(JsonNode doc, JsonNode schema, Set<String> checked, String key) {
        if (schema.has("$ref")) {
            String ref = schema.path("$ref").asString();
            if (!checked.add(ref)) return;
            schema = doc.at(ref.substring(1));
            assertThat(schema.isMissingNode()).as(ref).isFalse();
        }
        if (schema.has("items")) checkFields(doc, schema.path("items"), checked, key);
        for (var field : schema.path("properties").properties()) {
            String path = key + "." + field.getKey();
            chinese(field.getValue().path("description"), path);
            checkFields(doc, field.getValue(), checked, path);
        }
    }

    private static void chinese(JsonNode text, String location) {
        assertThat(text.asString("")).as(location).containsPattern("[一-鿿]");
    }

    private static WebApplicationContextRunner controller(WebApplicationContextRunner runner, String name) {
        try {
            return register(runner, Class.forName(name));
        } catch (ClassNotFoundException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static <T> WebApplicationContextRunner register(WebApplicationContextRunner runner, Class<T> type) {
        return runner.withBean(type, () -> mock(type));
    }
}
