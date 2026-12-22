package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;

import com.rigour.mall.catalog.api.CategoryDirectory;
import com.rigour.mall.catalog.api.CategoryDirectory.CategorySaveCommand;
import com.rigour.mall.catalog.api.CategoryDirectory.CategoryStatus;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.integration.cos.CosObjectStorage;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Testcontainers
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@ExtendWith(OutputCaptureExtension.class)
@ActiveProfiles("local")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CatalogListingWorkflowTest {
    @Container
    static final MySQLContainer mysql = new MySQLContainer("mysql:8.4.13.1");

    @Container
    static final GenericContainer<?> redis =
            new GenericContainer<>("redis:8.2.11").withExposedPorts(6379);

    private static final String PASSWORD = UUID.randomUUID().toString();
    private static final String ADMIN = "/api/admin/v1/catalog";
    private static final String MINI = "/api/mini/v1/catalog";
    private static final String LISTINGS = ADMIN + "/listings";
    private static final String SALEABLE = ADMIN + "/products/saleable-options";

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", mysql::getJdbcUrl);
        properties.add("spring.datasource.username", mysql::getUsername);
        properties.add("spring.datasource.password", mysql::getPassword);
        properties.add("spring.data.redis.host", redis::getHost);
        properties.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
        properties.add("spring.flyway.enabled", () -> "true");
        properties.add("mall.dev.username", () -> "catalog-tester");
        properties.add("mall.dev.password", () -> PASSWORD);
    }

    @LocalServerPort int port;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @MockitoSpyBean CosObjectStorage storage;
    private final HttpClient client = HttpClient.newHttpClient();

    @Test
    void listingPublishesFromActiveSkuAndHidesAfterMasterDisableOrWithdrawal(CapturedOutput output)
            throws Exception {
        seedCatalog();
        var unauthorized = send("GET", LISTINGS, null, null, null);
        assertThat(unauthorized.statusCode()).isEqualTo(401);
        String unauthorizedTrace = unauthorized.headers().firstValue("X-Trace-Id").orElseThrow();

        JsonNode login = response(200, send("POST", "/api/admin/v1/auth/login",
                Map.of("username", "catalog-tester", "password", PASSWORD), null, null));
        String token = login.get("accessToken").asString();

        JsonNode options = response(200, send("GET", ADMIN + "/products/options", null, token, null));
        assertThat(options.get("items")).hasSize(2);
        assertThat(options.get("items").get(0).get("skuCode").asString()).isEqualTo("QA-SKU-BLUE");
        assertThat(response(200, send("GET", ADMIN + "/categories/options?enabledOnly=true", null, token, null))
                .get("items")).hasSize(1);

        var draft = Map.of(
                "productCode", "QA-PRODUCT", "skuCode", "QA-SKU-BLUE", "saleUnitMode", "CASE",
                "boxQty", 6, "description", "测试在售商品",
                "imageFileKeys", List.of("catalog/qa-blue.png", "catalog/qa-side.png"));
        String coverUrl = "https://qa-catalog.example.test/catalog/qa-blue.png";
        doReturn(Optional.of(coverUrl)).when(storage).publicImageUrl("catalog/qa-blue.png");
        doReturn(Optional.of("https://qa-catalog.example.test/catalog/qa-new.png"))
                .when(storage).publicImageUrl("catalog/qa-new.png");
        verifySaleableProducts(token, coverUrl);
        // 选品必须提交同属一个有效商品的两个编号，货架编号由后端在校验通过后分配。
        for (String required : List.of("productCode", "skuCode")) {
            var incomplete = new HashMap<>(draft);
            incomplete.remove(required);
            var problem = response(400, send("POST", LISTINGS, incomplete, token, "missing-" + required));
            assertThat(problem.get("code").asString()).isEqualTo("VALIDATION_FAILED");
            assertThat(problem.get("detail").asString()).contains("请选择商品");
            assertThat(problem.at("/errors/0/field").asString()).isEqualTo(required);
            assertThat(problem.at("/errors/0/message").asString()).contains("请选择商品");
        }
        for (String field : List.of("saleProductNo", "id")) {
            var assigned = new HashMap<String, Object>(draft);
            assigned.put(field, "ZS17");
            var issue = response(400, send("POST", LISTINGS, assigned, token, "reject-" + field));
            assertThat(issue.path("reasonCode").asString()).isEqualTo("73000136");
            assertThat(issue.path("reason").asString()).isEqualTo("LISTING_NUMBER_ASSIGNED");
            assertThat(issue.at("/errors/0/field").asString()).isEqualTo(field);
        }
        var mismatched = new HashMap<>(draft);
        mismatched.put("productCode", "QA-PRODUCT-HIDDEN");
        assertThat(response(409, send("POST", LISTINGS, mismatched, token, "wrong-product"))
                .get("code").asString()).isEqualTo("STATE_CONFLICT");
        // 主档启用但销售单位异常时，选品和新增不能先放行、等到结算才失败。
        jdbc.update("UPDATE catalog_sku SET sale_uom='INVALID' WHERE sku_code='QA-SKU-BLUE'");
        var choices = findProduct(response(200, send("GET", SALEABLE, null, token, null)), "QA-PRODUCT");
        assertThat(choices.get("skus")).hasSize(1);
        assertThat(choices.at("/skus/0/skuCode").asString()).isEqualTo("QA-SKU-RED");
        response(409, send("POST", LISTINGS, draft, token, "invalid-master-unit"));
        jdbc.update("UPDATE catalog_sku SET sale_uom='BOX' WHERE sku_code='QA-SKU-BLUE'");
        JsonNode created = response(201, send("POST", LISTINGS, draft, token, "create-draft"));
        assertThat(created.get("version").asLong()).isEqualTo(1);
        String number = created.get("saleProductNo").asString();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM catalog_listing_image
                WHERE sale_product_no=? AND is_cover=1 AND JSON_LENGTH(file_ref)=2
                  AND file_ref->>'$.file_key'='catalog/qa-blue.png' AND file_ref->>'$.url'=?
                """, Integer.class, number, coverUrl)).isEqualTo(1);
        String detailPath = LISTINGS + "/" + number;
        String miniDetailPath = MINI + "/products/" + number;
        String legacyNumber = "SAL-125866570681401344";
        String previousNumber = "SAL-1797232514125-1";
        jdbc.update("""
                UPDATE catalog_listing SET legacy_sale_product_no = ?, previous_sale_product_no = ?
                WHERE sale_product_no = ?
                """, legacyNumber, previousNumber, number);
        String legacyDetailPath = LISTINGS + "/" + legacyNumber;
        String previousDetailPath = LISTINGS + "/" + previousNumber;
        assertThat(number).matches("ZS[1-9][0-9]{0,18}");
        assertThat(response(201, send("POST", LISTINGS, draft, token, "create-draft"))).isEqualTo(created);
        assertThat(response(409, send("POST", LISTINGS, draft, token, "duplicate-sku"))
                .get("code").asString()).isEqualTo("DUPLICATE_RESOURCE");
        var invalidCasePack = new HashMap<>(draft);
        invalidCasePack.put("casePackQty", 7);
        var packProblem = response(400, send("POST", LISTINGS, invalidCasePack, token, "invalid-case-pack"));
        assertThat(packProblem.get("reason").asString()).isEqualTo("LISTING_CASE_QUANTITY_INVALID");
        assertThat(packProblem.get("reasonCode").isString()).isTrue();
        assertThat(packProblem.get("reasonCode").asString()).isEqualTo("73000035");
        assertThat(packProblem.get("detail").asString()).contains("整箱数量", "每售卖单位件数");
        assertThat(packProblem.at("/errors/0/field").asString()).isEqualTo("casePackQty");

        var changedDraft = new HashMap<>(draft);
        changedDraft.put("description", "不同内容");
        var mismatch = send("POST", LISTINGS, changedDraft, token, "create-draft");
        var replayConflict = response(409, mismatch);
        assertThat(replayConflict.get("reason").asString()).isEqualTo("LISTING_REQUEST_KEY_REUSED");
        assertThat(replayConflict.get("reasonCode").isString()).isTrue();
        assertThat(replayConflict.get("reasonCode").asString()).isEqualTo("73000041");
        assertThat(replayConflict.get("detail").asString()).contains("提交内容", "核对").doesNotContain("Idempotency-Key");
        assertThat(replayConflict.get("traceId").asString())
                .isEqualTo(mismatch.headers().firstValue("X-Trace-Id").orElseThrow());

        JsonNode detail = response(200, send("GET", detailPath, null, token, null));
        assertThat(detail.get("saleProductNo").asString()).isEqualTo(number);
        assertThat(detail.get("productCode").asString()).isEqualTo("QA-PRODUCT");
        assertThat(detail.get("skuCode").asString()).isEqualTo("QA-SKU-BLUE");
        assertThat(detail.get("status").asString()).isEqualTo("PENDING");
        assertThat(detail.get("publishingStatus").asString()).isEqualTo("UNPUBLISHED");
        assertThat(detail.get("productStatus").asString()).isEqualTo("PENDING");
        assertThat(detail.get("defaultPackQty").asInt()).isEqualTo(6);
        assertThat(detail.get("casePackQty").asInt()).isEqualTo(6);

        assertThat(detail.get("images")).hasSize(2);
        assertThat(response(200, send("GET", legacyDetailPath, null, token, null))).isEqualTo(detail);
        assertThat(response(200, send("GET", previousDetailPath, null, token, null))).isEqualTo(detail);
        assertThat(detail.get("coverImage").get("file_key").asString()).isEqualTo("catalog/qa-blue.png");
        assertThat(detail.get("coverImage").get("url").asString()).isEqualTo(coverUrl);
        seedOperations(number);
        // 历史单据可能在货架首次发布时间缺失时已有成交。列表、详情、包括旧编号的删除接口共同保护原单。
        var linked = response(200, send("GET", previousDetailPath, null, token, null));
        assertThat(linked.get("allowedActions").toString()).doesNotContain("DELETE", "CHANGE_SKU");
        var linkedEdit = new HashMap<String, Object>(draft);
        linkedEdit.put("skuCode", "QA-SKU-RED");
        linkedEdit.put("version", 1);
        assertThat(response(409, send("PUT", legacyDetailPath, linkedEdit, token, "linked-draft-edit"))
                .get("reasonCode").asString()).isEqualTo("73000005");
        var rejected = response(409, send("DELETE", legacyDetailPath + "?version=1", null, token, "linked-draft"));
        assertThat(rejected.get("detail").asString()).contains("订单引用");
        JsonNode optionsAfterSave = response(200, send("GET", SALEABLE, null, token, null));
        JsonNode product = findProduct(optionsAfterSave, "QA-PRODUCT");
        assertThat(product.get("supplierCode").asString()).isEqualTo("QA-SUPPLY-01");
        assertThat(product.get("supplierName").asString()).isEqualTo("联调台球器材供应商");
        assertThat(product.at("/skus/0/alreadyListed").asBoolean()).isTrue();
        assertThat(product.at("/skus/1/alreadyListed").asBoolean()).isFalse();
        assertThat(output.getOut()).contains("operation=在售与促销选品", "paginated=false", "alreadyListedCount=1");
        jdbc.update("UPDATE supply_supplier SET short_name='联调器材' WHERE supplier_code='QA-SUPPLY-01'");
        JsonNode supplierOptions = response(200, send("GET", LISTINGS + "/supplier-options", null, token, null));
        assertThat(supplierOptions.get("items").get(0).get("supplierCode").asString()).isEqualTo("QA-SUPPLY-01");
        assertThat(supplierOptions.at("/items/0/supplierShortName").asString()).isEqualTo("联调器材");
        JsonNode matched = response(200, send("GET", LISTINGS + "?supplierCode=QA-SUPPLY-01", null, token, null));
        JsonNode row = matched.get("items").get(0);
        assertThat(matched.get("total").asLong()).isEqualTo(1);
        assertThat(new BigDecimal(row.get("costPrice").asString())).isEqualByComparingTo("6.35");
        assertThat(row.get("supplierName").asString()).isEqualTo("联调台球器材供应商");
        assertThat(row.get("stockQuantity").asLong()).isEqualTo(4);
        assertThat(row.get("stockWarning").asBoolean()).isTrue();
        assertThat(matched.at("/stats/offShelfCount").asInt()).isZero();
        assertThat(matched.at("/stats/pendingCount").asInt()).isOne();
        int publishedBefore = matched.at("/stats/publishedCategoryCount").asInt();
        assertThat(publishedBefore).isPositive();
        assertThat(row.get("totalSalesQuantity").asLong()).isEqualTo(27);
        assertThat(row.get("netSalesQuantity").asLong()).isEqualTo(27);
        verifyNetSales(token, number);
        assertThat(row.get("allowedActions").toString()).doesNotContain("DELETE");
        assertThat(row.get("coverImage").get("url").asString()).isEqualTo(coverUrl);
        JsonNode editOptions = response(200, send("GET", ADMIN + "/products/options?saleProductNo=" + number
                + "&keyword=QA-SKU-BLUE", null, token, null));
        assertThat(editOptions.get("items").get(0).get("supplierName").asString())
                .isEqualTo("联调台球器材供应商");
        assertThat(response(200, send("GET", ADMIN + "/products/options?saleProductNo=" + previousNumber
                + "&keyword=QA-SKU-BLUE", null, token, null))).isEqualTo(editOptions);
        assertThat(response(200, send("GET", LISTINGS + "?supplierCode=QA-NOT-FOUND", null, token, null))
                .get("total").asLong()).isZero();
        assertThat(response(200, send("GET", LISTINGS + "?status=PENDING&categoryCode=QA-CATEGORY", null, token, null))
                .get("stats").get("pendingCount").asInt()).isEqualTo(1);
        assertThat(send("GET", miniDetailPath, null, null, null).statusCode()).isEqualTo(404);
        assertThat(response(200, send("GET", MINI + "/categories", null, null, null))).isEmpty();

        String statusPath = detailPath + "/status";
        var publish = Map.of("status", "ON_SALE", "version", 1);
        setCategoryPublished(token, 901, 1, false);
        assertThat(response(200, send("GET", LISTINGS, null, token, null))
                .at("/stats/publishedCategoryCount").asInt()).isEqualTo(publishedBefore - 1);
        assertThat(response(409, send("PATCH", statusPath, publish, token, "unpublished-category"))
                .get("code").asString()).isEqualTo("STATE_CONFLICT");
        setCategoryPublished(token, 901, 2, true);
        jdbc.update("UPDATE catalog_sku SET min_sale_qty=1000001 WHERE sku_code='QA-SKU-BLUE'");
        assertThat(response(409, send("PATCH", statusPath, publish, token, "over-limit-quantity"))
                .get("detail").asString()).contains("起订数量");
        jdbc.update("UPDATE catalog_sku SET min_sale_qty=2,base_price=9999999999999999.99 WHERE sku_code='QA-SKU-BLUE'");
        assertThat(response(409, send("PATCH", statusPath, publish, token, "over-limit-price"))
                .get("detail").asString()).contains("起订数量");
        jdbc.update("UPDATE catalog_sku SET min_sale_qty=0,base_price=10.25 WHERE sku_code='QA-SKU-BLUE'");
        response(409, send("PATCH", statusPath, publish, token, "invalid-master-minimum"));
        var editInvalid = new HashMap<String, Object>(draft);
        editInvalid.put("version", 1);
        response(409, send("PUT", detailPath, editInvalid, token, "edit-invalid-master"));
        assertThat(response(200, send("GET", detailPath, null, token, null)).get("version").asInt()).isEqualTo(1);
        assertThat(send("GET", miniDetailPath, null, null, null).statusCode()).isEqualTo(404);
        jdbc.update("UPDATE catalog_sku SET min_sale_qty=2 WHERE sku_code='QA-SKU-BLUE'");
        // 已保存的历史图集在发布时也要复核，不能重复使用同一张图片。
        var sideImage = """
                UPDATE catalog_listing_image SET file_ref=JSON_SET(file_ref,'$.file_key',?)
                WHERE sale_product_no=? AND is_cover=0 AND deleted=0
                """;
        assertThat(jdbc.update(sideImage, "catalog/qa-blue.png", number)).isOne();
        var duplicate = response(400, send("PATCH", statusPath, publish, token, "duplicate-history-image"));
        assertThat(duplicate.get("detail").asString()).contains("重复");
        jdbc.update(sideImage, "catalog/qa-side.png", number);
        // 模拟历史副图不属于当前公桶。两种发布路径均拒绝，不能只核验封面。
        doThrow(BizException.badRequest("历史效果图不属于商城公桶"))
                .when(storage).requirePublicImageReference("catalog/qa-side.png");
        var invalidPublish = response(400, send("PATCH", statusPath, publish, token, "invalid-old-image"));
        assertThat(invalidPublish.get("detail").asString()).contains("重新上传").doesNotContain("公桶", "qa-side.png");
        var withOldImage = new HashMap<String, Object>(draft);
        withOldImage.put("status", "ON_SALE");
        withOldImage.put("version", 1);
        var invalidEdit = response(400, send("PUT", detailPath, withOldImage, token, "invalid-edit-image"));
        assertThat(invalidEdit.at("/errors/0/field").asString()).isEqualTo("imageFileKeys");
        assertThat(invalidEdit.get("detail").asString()).contains("重新上传").doesNotContain("公桶", "qa-side.png");
        assertThat(send("GET", miniDetailPath, null, null, null).statusCode()).isEqualTo(404);
        doNothing().when(storage).requirePublicImageReference("catalog/qa-side.png");
        JsonNode published = response(200, send("PATCH", previousDetailPath + "/status", publish, token, "publish"));
        assertThat(published.get("version").asLong()).isEqualTo(2);
        assertThat(response(200, send("GET", detailPath, null, token, null)).get("publishingStatus").asString())
                .isEqualTo("PUBLISHED");
        assertThat(response(200, send("PATCH", statusPath, publish, token, "publish"))).isEqualTo(published);
        assertThat(response(200, send("PATCH", legacyDetailPath + "/status", publish, token, "publish")))
                .isEqualTo(published);
        assertThat(response(409, send("PATCH", statusPath, publish, token, "stale"))
                .get("code").asString()).isEqualTo("VERSION_CONFLICT");

        JsonNode publicCategories = response(200, send("GET", MINI + "/categories", null, null, null));
        assertThat(publicCategories.get(0).get("categoryCode").asString()).isEqualTo("QA-CATEGORY");
        JsonNode publicList = response(200, send("GET", MINI + "/products?sort=PRICE_ASC", null, null, null));
        assertThat(publicList.get("items")).hasSize(1);
        assertThat(publicList.get("items").get(0).get("coverImage").get("url").asString()).isEqualTo(coverUrl);
        JsonNode publicOffer = publicList.get("items").get(0).get("defaultOffer");
        assertThat(new BigDecimal(publicOffer.get("listPrice").asString())).isEqualByComparingTo("61.50");
        assertThat(publicOffer.get("packQty").asInt()).isEqualTo(6);
        assertThat(publicOffer.get("minSaleQty").asInt()).isEqualTo(2);
        var noQuantity = send("GET", miniDetailPath + "?quantity=0", null, null, null);
        assertThat(noQuantity.headers().firstValue("Content-Type").orElseThrow()).startsWith("application/problem+json");
        var invalidQuantity = response(400, noQuantity);
        assertThat(invalidQuantity.get("traceId").asString()).isEqualTo(noQuantity.headers().firstValue("X-Trace-Id").orElseThrow());
        assertThat(invalidQuantity.get("code").asString()).isEqualTo("INVALID_PARAMETER");
        assertThat(invalidQuantity.get("reason").asString()).isEqualTo("MINI_QUANTITY_INVALID");
        assertThat(invalidQuantity.get("reasonCode").isString()).isTrue();
        assertThat(invalidQuantity.get("reasonCode").asString()).isEqualTo("73000111");
        assertThat(invalidQuantity.get("detail").asString()).contains("购买数量", "1000000");
        assertThat(invalidQuantity.at("/errors/0/field").asString()).isEqualTo("quantity");
        var invalidProvince = response(400, send("GET", MINI + "/products?cityCode=410300", null, null, null));
        assertThat(invalidProvince.get("detail").asString()).contains("请选择收货省份");
        assertThat(invalidProvince.at("/errors/0/field").asString()).isEqualTo("provinceCode");
        var publicDetail = response(200, send("GET", miniDetailPath, null, null, null));
        assertThat(publicDetail.get("buyable").asBoolean()).isTrue();
        // 副图无法解析公开地址时，商城详情不回显历史对象键。
        assertThat(publicDetail.toString()).doesNotContain("catalog/qa-side.png");
        assertThat(publicDetail.get("images").get(0).get("url").asString()).isEqualTo(coverUrl);
        assertThat(response(200, send("GET", MINI + "/products/" + legacyNumber, null, null, null)))
                .isEqualTo(publicDetail);
        assertThat(response(200, send("GET", MINI + "/products/" + previousNumber, null, null, null)))
                .isEqualTo(publicDetail);

        verifyCategoryVisibility(token, number, previousNumber);

        // 禁用主档后，即使货架还是在售也不能从公开目录读取。
        jdbc.update("UPDATE catalog_sku SET status = 'DISABLED' WHERE sku_code = 'QA-SKU-BLUE'");
        assertThat(response(404, send("GET", miniDetailPath, null, null, null)).get("detail").asString())
                .contains("已下架", "重新选择");
        jdbc.update("UPDATE catalog_sku SET status = 'ENABLED' WHERE sku_code = 'QA-SKU-BLUE'");

        var edit = Map.of("saleUnitMode", "SINGLE", "boxQty", 1, "casePackQty", 12, "description", "编辑后商品",
                "imageFileKeys", List.of("catalog/qa-new.png"), "version", 2);
        String lowercaseDetailPath = LISTINGS + "/" + number.toLowerCase(Locale.ROOT);
        JsonNode updated = response(200, send("PUT", lowercaseDetailPath, edit, token, "edit"));
        assertThat(updated.get("version").asLong()).isEqualTo(3);
        assertThat(updated.get("saleProductNo").asString()).isEqualTo(number);
        assertThat(response(200, send("PUT", lowercaseDetailPath, edit, token, "edit"))).isEqualTo(updated);
        var changedPack = new HashMap<>(edit);
        changedPack.put("casePackQty", 13);
        assertThat(response(409, send("PUT", lowercaseDetailPath, changedPack, token, "edit"))
                .get("code").asString()).isEqualTo("STATE_CONFLICT");
        var edited = response(200, send("GET", detailPath, null, token, null));
        assertThat(edited.get("casePackQty").asInt()).isEqualTo(12);
        assertThat(edited.get("boxQty").asInt()).isEqualTo(1);
        assertThat(edited.get("defaultPackQty").asInt()).isEqualTo(6);
        var editedPublic = response(200, send("GET", miniDetailPath, null, null, null));
        // 改成按件售卖后，小程序与后台的可用量和预警应一致，均排除停用或已删除的库存。
        assertThat(edited.get("stockQuantity")).isEqualTo(row.get("stockQuantity"));
        assertThat(editedPublic.at("/purchase/stockQuantity").asLong()).isEqualTo(4);
        assertThat(editedPublic.at("/purchase/stockWarning").asBoolean()).isTrue();
        assertThat(editedPublic.get("images").get(0).get("file_key").asString()).isEqualTo("catalog/qa-new.png");
        assertThat(editedPublic.get("offers").get(0).get("packQty").asInt()).isEqualTo(1);
        assertThat(new BigDecimal(editedPublic.get("offers").get(0).get("listPrice").asString()))
                .isEqualByComparingTo("10.25");
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM catalog_listing_image WHERE sale_product_no = ? AND deleted = 1",
                Long.class, number)).isEqualTo(2);

        var withdraw = Map.of("status", "OFF_SHELF", "version", 3);
        assertThat(response(200, send("PATCH", statusPath, withdraw, token, "withdraw"))
                .get("status").asString()).isEqualTo("OFF_SHELF");
        var withdrawn = response(200, send("GET", LISTINGS, null, token, null));
        assertThat(withdrawn.at("/stats/offShelfCount").asInt()).isOne();
        assertThat(withdrawn.at("/stats/pendingCount").asInt()).isZero();
        // 旧链接、无效编号与不存在的商品使用同一错误，不能由公开接口查出下架货架。
        for (String link : List.of(number, legacyNumber, previousNumber, "ZS999999", "Z".repeat(41))) {
            var hidden = response(404, send("GET", MINI + "/products/" + link, null, null, null));
            assertThat(hidden.get("code").asString()).isEqualTo("NOT_FOUND");
            assertThat(hidden.get("reason").asString()).isEqualTo("MINI_PRODUCT_UNAVAILABLE");
            assertThat(hidden.get("reasonCode").isString()).isTrue();
            assertThat(hidden.get("reasonCode").asString()).isEqualTo("73000022");
            assertThat(hidden.get("detail").asString()).contains("已下架", "重新选择");
            assertThat(hidden.has("offers")).isFalse();
            assertThat(hidden.has("purchase")).isFalse();
        }
        for (String search : List.of("/products", "/products?sort=HOT", "/products?keyword=" + number)) {
            assertThat(response(200, send("GET", MINI + search, null, null, null)).get("total").asLong()).isZero();
        }
        assertThat(response(200, send("GET", MINI + "/categories", null, null, null))).isEmpty();
        assertThat(response(200, send("PATCH", statusPath, publish, token, "publish"))).isEqualTo(published);

        // 直接关联的货架已停售，才允许撤销品类发布。重新发布品类后，商品仍需单独上架。
        setCategoryPublished(token, 901, 5, false);
        var relist = Map.of("status", "ON_SALE", "version", 4);
        assertThat(response(409, send("PATCH", statusPath, relist, token, "relist-hidden-category"))
                .get("code").asString()).isEqualTo("STATE_CONFLICT");
        setCategoryPublished(token, 901, 6, true);
        response(404, send("GET", miniDetailPath, null, null, null));
        assertThat(response(200, send("PATCH", statusPath, relist, token, "relist-after-category"))
                .get("status").asString()).isEqualTo("ON_SALE");
        var restored = response(200, send("GET", miniDetailPath, null, null, null));
        assertThat(restored.get("buyable").asBoolean()).isTrue();
        assertThat(response(200, send("GET", MINI + "/products/" + previousNumber, null, null, null)))
                .isEqualTo(restored);

        var redDraft = new HashMap<>(draft);
        redDraft.put("skuCode", "QA-SKU-RED");
        redDraft.put("saleUnitMode", "SINGLE");
        redDraft.put("boxQty", 1);
        redDraft.put("casePackQty", 9);

        HttpRequest repeated = request("POST", LISTINGS, redDraft, token, "parallel-create");
        var first = client.sendAsync(repeated, HttpResponse.BodyHandlers.ofString());
        var second = client.sendAsync(repeated, HttpResponse.BodyHandlers.ofString());
        JsonNode red = response(201, first.join());
        assertThat(red).isEqualTo(response(201, second.join()));
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM catalog_listing WHERE sku_code = 'QA-SKU-RED'",
                Long.class)).isEqualTo(1);
        String redPath = LISTINGS + "/" + red.get("saleProductNo").asString();
        assertThat(response(200, send("GET", redPath, null, token, null)).get("casePackQty").asInt()).isEqualTo(9);
        var editAndPublish = new HashMap<>(redDraft);
        editAndPublish.put("description", "已编辑并发布的红色规格");
        editAndPublish.put("status", "ON_SALE");
        editAndPublish.put("casePackQty", 18);
        editAndPublish.put("version", 1);
        JsonNode changedRed = response(200, send("PUT", redPath, editAndPublish, token, "edit-and-publish"));
        assertThat(changedRed.get("version").asLong()).isEqualTo(2);
        assertThat(response(200, send("PUT", redPath, editAndPublish, token, "edit-and-publish"))).isEqualTo(changedRed);
        JsonNode redDetail = response(200, send("GET", redPath, null, token, null));
        assertThat(redDetail.get("status").asString()).isEqualTo("ON_SALE");
        assertThat(redDetail.get("description").asString()).isEqualTo("已编辑并发布的红色规格");
        editAndPublish.put("status", "OFF_SHELF");
        editAndPublish.remove("casePackQty");
        editAndPublish.put("version", 2);
        response(200, send("PUT", redPath, editAndPublish, token, "edit-and-stop"));
        assertThat(response(200, send("GET", redPath, null, token, null)).get("casePackQty").asInt()).isEqualTo(18);

        editAndPublish.put("status", "PENDING");
        editAndPublish.put("description", "不应写入的描述");
        editAndPublish.put("version", 3);
        response(409, send("PUT", redPath, editAndPublish, token, "illegal-edit-transition"));
        assertThat(response(200, send("GET", redPath, null, token, null)).get("description").asString())
                .isEqualTo("已编辑并发布的红色规格");

        var unavailable = new BizException(ErrorCode.OBJECT_STORAGE_UNAVAILABLE, "当前对象存储未配置或未启用");
        doThrow(unavailable).when(storage).requirePublicImageReference(anyString());
        var reorder = Map.of("saleUnitMode", "SINGLE", "boxQty", 1, "description", "保留既有图片",
                "imageFileKeys", List.of("catalog/qa-side.png", "catalog/qa-blue.png"), "version", 3);
        JsonNode reordered = response(200, send("PUT", redPath, reorder, token, "retain-old-images"));
        assertThat(reordered.get("version").asLong()).isEqualTo(4);
        assertThat(response(200, send("GET", redPath, null, token, null))
                .get("coverImage").get("file_key").asString()).isEqualTo("catalog/qa-side.png");

        var removeImage = new HashMap<>(reorder);
        removeImage.put("imageFileKeys", List.of("catalog/qa-side.png"));
        removeImage.put("version", 4);
        assertThat(response(200, send("PUT", redPath, removeImage, token, "remove-old-image"))
                .get("version").asLong()).isEqualTo(5);
        assertThat(response(200, send("PUT", redPath, reorder, token, "retain-old-images"))).isEqualTo(reordered);

        var addImage = new HashMap<>(removeImage);
        addImage.put("imageFileKeys", List.of("catalog/qa-side.png", "catalog/qa-blue.png"));
        addImage.put("description", "配置缺失时不要写入");
        addImage.put("version", 5);
        var uploadUnavailable = response(503, send("PUT", redPath, addImage, token, "reject-new-image"));
        assertThat(uploadUnavailable.get("code").asString()).isEqualTo("OBJECT_STORAGE_UNAVAILABLE");
        assertThat(uploadUnavailable.get("detail").asString()).contains("稍后重试").doesNotContain("对象存储");
        JsonNode retained = response(200, send("GET", redPath, null, token, null));
        assertThat(retained.get("description").asString()).isEqualTo("保留既有图片");
        assertThat(retained.get("images")).hasSize(1);
        assertThat(retained.get("version").asLong()).isEqualTo(5);

        // 已有图集不能被清空。无图历史货架必须允许运营及时停售。
        var stop = new HashMap<>(addImage);
        stop.put("imageFileKeys", List.of());
        stop.put("status", "OFF_SHELF");
        response(400, send("PUT", redPath, stop, token, "cannot-clear-images"));
        jdbc.update("UPDATE catalog_listing_image SET deleted=1 WHERE sale_product_no=?", red.get("saleProductNo").asString());
        jdbc.update("UPDATE catalog_listing SET status='ON_SALE' WHERE sale_product_no=?", red.get("saleProductNo").asString());
        response(200, send("PUT", redPath, stop, token, "stop-without-image"));
        assertThat(response(200, send("GET", redPath, null, token, null)).get("status").asString()).isEqualTo("OFF_SHELF");

        JsonNode openApi = response(200, send("GET", "/v3/api-docs", null, null, null));
        // 小程序公开详情与后台主档详情必须分别生成模型，防止同名类型相互覆盖。
        var productSchema = openApi.get("paths").get(MINI + "/products/{saleProductNo}")
                .at("/get/responses/200/content/*~1*/schema/$ref").asString();
        assertThat(productSchema).isEqualTo("#/components/schemas/MiniProductDetail");
        assertThat(openApi.at("/components/schemas/MiniProductDetail/properties").propertyNames())
                .contains("saleProductNo", "offers", "buyable").doesNotContain("skus", "attributes");
        assertThat(openApi.at("/components/schemas/ProductDetail/properties").propertyNames())
                .contains("product", "attributes", "skus");
        assertThat(openApi.get("paths").get(LISTINGS + "/export").at("/get/description").asString())
                .contains("字典名称");
        var saleableOperation = openApi.get("paths").get(SALEABLE).get("get");
        assertThat(saleableOperation.get("operationId").asString()).isEqualTo("catalogAdminSaleableProducts");
        assertThat(saleableOperation.path("parameters").size()).isOne();
        assertThat(saleableOperation.at("/parameters/0/name").asString()).isEqualTo("scene");
        assertThat(saleableOperation.at("/parameters/0/required").asBoolean(false)).isFalse();
        JsonNode createFields = openApi.at("/components/schemas/CatalogListingCreateRequest/properties");
        assertThat(createFields.propertyNames()).contains("productCode", "skuCode").doesNotContain("saleProductNo");
        JsonNode statusOperation = openApi.get("paths").get(LISTINGS + "/{saleProductNo}/status").get("patch");
        assertThat(statusOperation.get("operationId").asString()).isEqualTo("catalogAdminChangeListingStatus");
        assertThat(statusOperation.get("requestBody").get("content").get("application/json")
                .get("schema").get("$ref").asString()).isEqualTo("#/components/schemas/CatalogListingStatusRequest");
        assertThat(openApi.get("components").get("schemas").get("CatalogListingStatusRequest")
                .get("properties").propertyNames()).containsExactlyInAnyOrder("status", "version");

        response(200, send("GET", LISTINGS + "?categoryCode=BAD%3Ccategory%3E&productName=PrivateSearch",
                null, token, null));
        assertThat(output.getOut())
                .contains("商品接口请求 traceId=" + unauthorizedTrace, "operation=货架状态变更", "status=OFF_SHELF",
                        "client=后台", "operation=公开商品详情", "httpStatus=401", "imageCount=", "casePackQty=12",
                        "input={saleProductNo=" + number, "result={saleProductNo=" + number,
                        "productCode=QA-PRODUCT", "skuCode=QA-SKU-BLUE", "categoryCode=QA-CATEGORY",
                        "categoryCodePresent=true", "productNamePresent=true")
                .doesNotContain(token, "catalog/qa-blue.png", "catalog/qa-new.png", "create-draft", "测试在售商品",
                        "BAD<category>", "PrivateSearch");
    }

    @Test
    void uploadsOnlyVerifiedImagesAndReturnsStablePublicUrls(CapturedOutput output) throws Exception {
        String token = response(200, send("POST", "/api/admin/v1/auth/login",
                Map.of("username", "catalog-tester", "password", PASSWORD), null, null))
                .get("accessToken").asString();
        byte[] png = Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAusB9YgdVd0AAAAASUVORK5CYII=");
        byte[] webp = Base64.getDecoder().decode("UklGRiIAAABXRUJQVlA4IBYAAAAwAQCdASoBAAEAAUAmJaQAA3AA/vuU");
        byte[] hiddenText = "not-an-image".getBytes(StandardCharsets.UTF_8);

        var wrongImage = response(400, multipart(token, List.of("first.png", "wrong.png"),
                List.of("image/png", "image/png"), List.of(png, hiddenText)));
        assertThat(wrongImage.get("code").asString()).isEqualTo("INVALID_IMAGE");
        assertThat(wrongImage.at("/errors/0/field").asString()).isEqualTo("files[1]");
        assertThat(wrongImage.get("detail").asString()).contains("第 2 张", "PNG").doesNotContain("wrong.png", "not-an-image");
        assertThat(response(400, multipart(token, List.of("wrong.webp"), List.of("image/webp"),
                List.of(png))).get("code").asString()).isEqualTo("INVALID_IMAGE");
        assertThat(response(413, multipart(token, List.of("large.png"), List.of("image/png"),
                List.of(new byte[8 * 1024 * 1024 + 1]))).get("code").asString()).isEqualTo("PAYLOAD_TOO_LARGE");
        String pngName = "mock-local-filename.png";
        String webpName = "mock-local-filename.webp";
        assertThat(response(503, multipart(token, List.of(pngName), List.of("image/png"), List.of(png)))
                .get("code").asString()).isEqualTo("OBJECT_STORAGE_UNAVAILABLE");

        String pngKey = "catalog/listings/mock-photo.png";
        String webpKey = "catalog/listings/mock-photo.webp";
        String publicBase = "https://preview.example.test/";
        doReturn(pngKey).when(storage).newPublicImageKey("png");
        doReturn(webpKey).when(storage).newPublicImageKey("webp");
        doReturn(Optional.of(publicBase + pngKey)).when(storage).publicImageUrl(pngKey);
        doReturn(Optional.of(publicBase + webpKey)).when(storage).publicImageUrl(webpKey);
        doNothing().when(storage).putPublicImage(anyString(), anyString(), anyLong(), any());

        JsonNode uploaded = response(200, multipart(token, List.of(pngName, webpName),
                List.of("image/png", "image/webp"), List.of(png, webp)));
        assertThat(uploaded).hasSize(2);
        assertThat(uploaded.get(0).get("fileName").asString()).isEqualTo(pngName);
        assertThat(uploaded.get(0).get("file_key").asString()).isEqualTo(pngKey);
        assertThat(uploaded.get(0).get("url").asString()).isEqualTo(publicBase + pngKey);
        assertThat(uploaded.get(1).get("contentType").asString()).isEqualTo("image/webp");
        assertThat(uploaded.get(1).get("sizeBytes").asLong()).isEqualTo(webp.length);

        JsonNode openApi = response(200, send("GET", "/v3/api-docs", null, null, null));
        JsonNode upload = openApi.get("paths").get(ADMIN + "/listing-images").get("post");
        assertThat(upload.get("operationId").asString()).isEqualTo("catalogAdminUploadImages");
        assertThat(upload.get("requestBody").get("content").get("multipart/form-data")
                .get("schema").get("properties").get("files").get("type").asString()).isEqualTo("array");
        assertThat(output.getOut()).contains("operation=上传商品效果图", "fileCount=2")
                .doesNotContain(pngName, webpName, pngKey, webpKey, publicBase, "not-an-image");
    }

    private HttpResponse<String> multipart(
            String token, List<String> names, List<String> types, List<byte[]> contents) throws Exception {
        String boundary = "MallCatalogTestBoundary";
        var parts = new ArrayList<byte[]>();
        for (int index = 0; index < names.size(); index++) {
            String header = "--" + boundary + "\r\n"
                    + "Content-Disposition: form-data; name=\"files\"; filename=\"" + names.get(index) + "\"\r\n"
                    + "Content-Type: " + types.get(index) + "\r\n\r\n";
            parts.add(header.getBytes(StandardCharsets.UTF_8));
            parts.add(contents.get(index));
            parts.add("\r\n".getBytes(StandardCharsets.UTF_8));
        }
        parts.add(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + ADMIN + "/listing-images"))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArrays(parts))
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private void setCategoryPublished(String token, long id, long version, boolean published) throws Exception {
        var result = response(200, send("PUT", ADMIN + "/categories/" + id + "/publish",
                Map.of("version", version, "published", published), token, null));
        assertThat(result.get("published").asBoolean()).isEqualTo(published);
        assertThat(result.get("enabled").asBoolean()).isTrue();
    }

    private void verifyCategoryVisibility(String token, String number, String alias) throws Exception {
        String detail = MINI + "/products/" + number;
        var before = response(200, send("GET", LISTINGS + "/" + number, null, token, null));
        var conflict = response(409, send("PUT", ADMIN + "/categories/901/publish",
                Map.of("version", 3, "published", false), token, null));
        assertThat(conflict.get("code").asString()).isEqualTo("STATE_CONFLICT");
        assertThat(conflict.get("detail").asString()).contains("请先下架");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM catalog_category
                WHERE id=901 AND published=1 AND enabled=1 AND version=3
                """, Long.class)).isEqualTo(1);
        assertThat(response(200, send("GET", LISTINGS + "/" + number, null, token, null))).isEqualTo(before);
        response(200, send("GET", detail, null, null, null));

        // 新接口已禁止这种组合，模拟历史数据以覆盖小程序对未发布品类的独立过滤。
        assertThat(jdbc.update("UPDATE catalog_category SET published=0, version=version+1 WHERE id=901"))
                .isEqualTo(1);
        assertThat(response(200, send("GET", MINI + "/categories", null, null, null))).isEmpty();
        var page = response(200, send("GET", MINI + "/products?categoryCode=QA-CATEGORY", null, null, null));
        assertThat(page.get("items")).isEmpty();
        assertThat(page.get("total").asLong()).isZero();
        response(404, send("GET", detail, null, null, null));
        response(404, send("GET", MINI + "/products/" + alias, null, null, null));
        assertThat(response(200, send("GET", LISTINGS + "/" + number, null, token, null))
                .get("status").asString()).isEqualTo("ON_SALE");
        setCategoryPublished(token, 901, 4, true);
        response(200, send("GET", detail, null, null, null));

        jdbc.update("""
                INSERT INTO catalog_category (id, code, name, parent_code, level, status, published) VALUES
                    (903, 'QA-ROOT', '台球', NULL, 1, 'ENABLED', 1),
                    (904, 'QA-PARENT', '球具', 'QA-ROOT', 2, 'ENABLED', 1)
                """);
        jdbc.update("UPDATE catalog_category SET parent_code='QA-PARENT', level=3 WHERE id=901");
        response(200, send("GET", detail, null, null, null));
        setCategoryPublished(token, 903, 1, false);
        assertThat(response(200, send("GET", MINI + "/categories", null, null, null))).isEmpty();
        response(404, send("GET", detail, null, null, null));
        setCategoryPublished(token, 903, 2, true);
        jdbc.update("UPDATE catalog_category SET status='DISABLED', enabled=0, published=0 WHERE id=904");
        response(404, send("GET", detail, null, null, null));
        jdbc.update("UPDATE catalog_category SET status='ENABLED', enabled=1, published=1 WHERE id=904");
        response(200, send("GET", detail, null, null, null));
    }

    private void verifySaleableProducts(String token, String coverUrl) throws Exception {
        response(401, send("GET", SALEABLE, null, null, null));
        jdbc.update("""
                UPDATE catalog_spu SET description='俱乐部竞技台球', image_key='catalog/qa-blue.png'
                WHERE code='QA-PRODUCT'
                """);
        jdbc.update("""
                INSERT INTO catalog_spu (id, code, name, category_code, master_status, enabled, deleted)
                VALUES (1201,'DRAFT','草稿','QA-CATEGORY','DRAFT',1,0),
                       (1202,'STOP','停售','QA-CATEGORY','DISCONTINUED',1,0),
                       (1203,'DISABLED','停用','QA-CATEGORY','ACTIVE',0,0),
                       (1204,'DELETED','删除','QA-CATEGORY','ACTIVE',1,1)
                """);
        jdbc.update("""
                INSERT INTO catalog_sku (id, product_code, sku_code, spec_summary, base_price, status, deleted)
                VALUES (1211,'QA-PRODUCT','QA-DISABLED-SKU','禁用规格',1.00,'DISABLED',0),
                       (1212,'QA-PRODUCT','QA-DELETED','删除规格',1.00,'ENABLED',1)
                """);
        // 同名未配规格的主档也应独立返回，覆盖超过原先首屏 20 条的情况。
        for (int i = 0; i < 20; i++) {
            jdbc.update("""
                    INSERT INTO catalog_spu (id, code, name, category_code, master_status, image_key)
                    VALUES (?, ?, '测试蓝球', 'QA-CATEGORY', 'ACTIVE', 'private/order/proof.png')
                    """, 1300 + i, "QA-EMPTY-" + i);
        }
        JsonNode products = response(200, send("GET", SALEABLE, null, token, null));
        assertThat(products.isArray()).isTrue();
        assertThat(products).hasSize(22);
        assertThat(products.toString()).doesNotContain("private/order", "costPrice", "QA-DISABLED-SKU", "QA-DELETED");
        for (JsonNode item : products) {
            assertThat(item.get("productCode").asString()).startsWith("QA-");
        }
        assertThat(findProduct(products, "QA-EMPTY-19").get("skus")).isEmpty();
        var inactive = findProduct(products, "QA-PRODUCT-HIDDEN");
        assertThat(inactive.get("categoryEnabled").asBoolean()).isFalse();
        assertThat(inactive.at("/skus/0/saleUnitMode").asString()).isEqualTo("SINGLE");
        var product = findProduct(products, "QA-PRODUCT");
        assertThat(product.get("categoryEnabled").asBoolean()).isTrue();
        assertThat(product.get("categoryName").asString()).isEqualTo("测试品类");
        assertThat(product.get("baseUnit").asString()).isEqualTo("件");
        assertThat(product.get("description").asString()).isEqualTo("俱乐部竞技台球");
        assertThat(product.at("/image/file_key").asString()).isEqualTo("catalog/qa-blue.png");
        assertThat(product.at("/image/url").asString()).isEqualTo(coverUrl);
        assertThat(product.get("skus")).hasSize(2);
        assertThat(product.at("/skus/0/skuCode").asString()).isEqualTo("QA-SKU-BLUE");
        assertThat(product.at("/skus/0/baseSalePrice").decimalValue()).isEqualByComparingTo("10.25");
        assertThat(product.at("/skus/0/saleUnitMode").asString()).isEqualTo("CASE");
        assertThat(product.at("/skus/0/defaultPackQty").asInt()).isEqualTo(6);
        assertThat(product.at("/skus/0/alreadyListed").asBoolean()).isFalse();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM catalog_listing", Integer.class)).isZero();
    }

    private static JsonNode findProduct(JsonNode products, String code) {
        for (JsonNode product : products) {
            if (code.equals(product.get("productCode").asString())) {
                return product;
            }
        }
        throw new AssertionError("候选列表缺少商品 " + code);
    }

    @Test
    @Order(Integer.MAX_VALUE - 1)
    void promotionButtonIsIndependentOfListingActions(
            @Autowired CategoryDirectory categories, @Autowired StaffPlatform operators) throws Exception {
        String admin = response(200, send("POST", "/api/admin/v1/auth/login",
                Map.of("username", "catalog-tester", "password", PASSWORD), null, null)).get("accessToken").asString();
        var category = categories.create(new CategorySaveCommand(null, "促销权限品类", "促销", "促销",
                "images/cloth.jpg", "买赠权限", null, 0, null, null, CategoryStatus.ENABLED, false),
                operators.access("catalog-tester").id());
        setCategoryPublished(admin, category.id(), 1, true);
        var item = draftProduct(admin, category.id(), "买赠权限", 8, "15.80", "catalog/item.png");
        String promo = draftUser(admin, "PROMO_ONLY", "onSale.promotions");
        String listing = draftUser(admin, "SHELF_ONLY", "onSale.create", "onSale.edit", "onSale.status", "onSale.delete");
        for (String picker : List.of(SALEABLE, ADMIN + "/products/options")) {
            response(200, send("GET", picker + "?scene=PROMOTION", null, promo, null));
            response(403, send("GET", picker + "?scene=PROMOTION", null, listing, null));
            response(403, send("GET", picker + "?scene=LISTING", null, promo, null));
            response(200, send("GET", picker + "?scene=LISTING", null, listing, null));
        }
        response(403, send("POST", LISTINGS, item, promo, "promo-no-create"));
        var created = response(201, send("POST", LISTINGS, item, listing, "shelf-create"));
        String path = LISTINGS + "/" + created.get("saleProductNo").asString();
        var draft = new HashMap<>(item);
        draft.put("version", 1);
        response(403, send("PUT", path, draft, promo, "promo-no-edit"));
        response(403, send("PATCH", path + "/status", Map.of("status", "ON_SALE", "version", 1), promo, "promo-no-publish"));
        response(403, send("DELETE", path + "?version=1", null, promo, "promo-no-delete"));
        assertThat(response(200, send("GET", path, null, promo, null)).get("allowedActions").toString())
                .isEqualTo("[\"VIEW\"]");
        assertThat(send("DELETE", path + "?version=1", null, listing, "shelf-delete").statusCode()).isEqualTo(204);

        String rules = "/api/admin/v1/promotions/rules";
        String defaults = "/api/admin/v1/promotions/default";
        var condition = Map.of("skuCode", item.get("skuCode"), "quantity", 2, "unitMode", "SINGLE");
        var gift = Map.of("skuCode", item.get("skuCode"), "quantity", 1, "unitMode", "SINGLE");
        var rule = Map.of("name", "同规格买二送一", "condition", condition, "gift", gift, "minOrderAmount", 100);
        response(403, send("GET", rules, null, listing, null));
        response(403, send("POST", rules, rule, listing, "shelf-no-create"));
        var saved = response(201, send("POST", rules, rule, promo, "promo-create"));
        String rulePath = rules + "/" + saved.get("ruleNo").asString();
        var details = response(200, send("GET", rulePath, null, promo, null));
        assertThat(details.get("allowedActions").toString()).contains("EDIT", "ACTIVATE", "DELETE");
        var enable = Map.of("active", true, "version", 1);
        response(403, send("GET", rulePath, null, listing, null));
        response(403, send("DELETE", rulePath + "?version=1", null, listing, "shelf-no-delete"));
        response(403, send("PATCH", rulePath + "/status", enable, listing, "shelf-no-status"));
        var active = response(200, send("PATCH", rulePath + "/status", enable, promo, "promo-activate"));
        assertThat(active.get("allowedActions").toString()).contains("EDIT", "DEACTIVATE").doesNotContain("DELETE");
        var change = new HashMap<String, Object>(rule);
        change.put("version", 2);
        change.put("minOrderAmount", 150);
        response(403, send("PUT", rulePath, change, listing, "shelf-no-edit"));
        response(200, send("PUT", rulePath, change, promo, "promo-live"));
        var configured = response(200, send("GET", rulePath, null, promo, null));
        assertThat(configured.get("status").asString()).isEqualTo("ACTIVE");
        assertThat(configured.get("minOrderAmount").decimalValue()).isEqualByComparingTo("150");
        response(409, send("PUT", rulePath, change, promo, "promo-stale"));
        response(200, send("PATCH", rulePath + "/status", Map.of("active", false, "version", 3), promo, "promo-pause"));
        response(409, send("DELETE", rulePath + "?version=4", null, promo, "promo-no-history-delete"));
        String other = response(201, send("POST", rules, rule, promo, "promo-other")).get("ruleNo").asString();
        assertThat(send("DELETE", rules + "/" + other + "?version=1", null, promo, "promo-delete").statusCode())
                .isEqualTo(204);

        var config = Map.of("enabled", true, "minOrderAmount", 200, "gift", gift, "version", 0);
        response(403, send("PUT", defaults, config, listing, "shelf-no-default"));
        var initial = response(200, send("PUT", defaults, config, promo, "promo-default"));
        String defaultPath = rules + "/" + initial.get("ruleNo").asString();
        response(200, send("PATCH", defaultPath + "/status", enable, promo, "promo-default-live"));
        response(200, send("PUT", defaults, Map.of("enabled", false, "version", 2), promo, "promo-disable"));
        var disabled = response(200, send("GET", rules, null, promo, null)).get("defaultPromotion");
        assertThat(disabled.get("status").asString()).isEqualTo("DISABLED");
        assertThat(disabled.get("allowedActions").toString()).isEqualTo("[\"ENABLE_DEFAULT\"]");
        response(200, send("PUT", defaults, Map.of("enabled", true, "version", 3), promo, "promo-enable"));
        assertThat(response(200, send("GET", defaultPath, null, promo, null)).get("status").asString()).isEqualTo("DRAFT");
    }

    /** 原有接口用例统计全部在售主档，因此本用例的独立接口样本排在其后创建。 */
    @Test
    @Order(Integer.MAX_VALUE)
    void onlyUnreferencedNeverPublishedDraftCanChangeSku(
            @Autowired CategoryDirectory categories, @Autowired StaffPlatform operators) throws Exception {
        String token = response(200, send("POST", "/api/admin/v1/auth/login",
                Map.of("username", "catalog-tester", "password", PASSWORD), null, null)).get("accessToken").asString();
        var category = categories.create(new CategorySaveCommand(null, "换规格测试", "换规", "换规格",
                "images/cloth.jpg", "草稿选品", null, 0, null, null, CategoryStatus.ENABLED, false),
                operators.access("catalog-tester").id());
        setCategoryPublished(token, category.id(), 1, true);

        var first = draftProduct(token, category.id(), "原款", 12, "18.50", "catalog/first.png");
        var second = draftProduct(token, category.id(), "新款", 6, "21.35", "catalog/second.png");
        var third = draftProduct(token, category.id(), "备用款", 4, "32.10", "catalog/third.png");
        var saved = response(201, send("POST", LISTINGS, first, token, "draft-create"));
        String number = saved.get("saleProductNo").asString();
        String path = LISTINGS + "/" + number;
        var draft = response(200, send("GET", path, null, token, null));
        assertThat(draft.get("allowedActions").toString()).contains("CHANGE_SKU");
        assertThat(draft.path("firstPublishedAt").isNull()).isTrue();
        var target = new HashMap<>(second);
        target.put("version", 1);
        String editor = draftUser(token, "DRAFT_EDITOR", "onSale.edit");
        String viewer = draftUser(token, "DRAFT_VIEWER");
        response(200, send("GET", SALEABLE, null, editor, null));
        response(403, send("GET", SALEABLE + "?scene=PROMOTION", null, editor, null));
        response(403, send("POST", LISTINGS, second, editor, "no-create"));
        response(403, send("GET", SALEABLE, null, viewer, null));
        assertThat(response(200, send("GET", path, null, viewer, null)).get("allowedActions").toString())
                .doesNotContain("EDIT", "CHANGE_SKU");
        response(403, send("PUT", path, target, viewer, "no-edit"));
        var unauthorizedPublish = new HashMap<>(target);
        unauthorizedPublish.put("status", "ON_SALE");
        assertThat(response(403, send("PUT", path, unauthorizedPublish, editor, "no-publish"))
                .get("reasonCode").asString()).isEqualTo("73000003");
        var incomplete = new HashMap<>(target);
        incomplete.remove("productCode");
        assertThat(response(400, send("PUT", path, incomplete, editor, "draft-replace"))
                .path("reasonCode").asString()).isEqualTo("73000029");
        var mismatch = new HashMap<>(target);
        mismatch.put("productCode", first.get("productCode"));
        assertThat(response(409, send("PUT", path, mismatch, editor, "draft-replace"))
                .path("reasonCode").asString()).isEqualTo("73000031");
        var empty = new HashMap<>(target);
        empty.put("imageFileKeys", List.of());
        assertThat(response(400, send("PUT", path, empty, editor, "draft-replace"))
                .path("reasonCode").asString()).isEqualTo("73000004");
        assertThat(response(200, send("GET", path, null, token, null))).isEqualTo(draft);

        setCategoryPublished(token, category.id(), 2, false);
        assertThat(response(409, send("PUT", path, unauthorizedPublish, token, "unpublished-category-edit"))
                .get("reasonCode").asString()).isEqualTo("73000030");
        // 未发布的品类允许保留草稿，但发布必须重新验证完整的品类链。
        var updated = response(200, send("PUT", path, target, editor, "draft-replace"));
        setCategoryPublished(token, category.id(), 3, true);
        assertThat(updated.get("saleProductNo").asString()).isEqualTo(number);
        assertThat(updated.get("version").asLong()).isEqualTo(2);
        assertThat(response(200, send("PUT", path, target, editor, "draft-replace"))).isEqualTo(updated);
        response(409, send("PUT", path, target, token, "stale-version"));
        var detail = response(200, send("GET", path, null, token, null));
        assertThat(detail.get("skuCode").asString()).isEqualTo(second.get("skuCode"));
        assertThat(detail.get("productCode").asString()).isEqualTo(second.get("productCode"));
        assertThat(detail.get("casePackQty").asInt()).isEqualTo(6);
        assertThat(detail.at("/coverImage/file_key").asString()).isEqualTo("catalog/second.png");
        assertThat(detail.get("description").asString()).isEqualTo("新款");
        assertThat(detail.get("status").asString()).isEqualTo("PENDING");
        assertThat(jdbc.queryForMap("""
                SELECT display_title, sale_price, version FROM catalog_listing WHERE sale_product_no = ?
                """, number)).containsEntry("display_title", "换规格新款")
                .containsEntry("sale_price", new BigDecimal("21.35"));
        JsonNode options = response(200, send("GET", SALEABLE, null, token, null));
        assertThat(findProduct(options, first.get("productCode").toString()).at("/skus/0/alreadyListed").asBoolean())
                .isFalse();
        assertThat(findProduct(options, second.get("productCode").toString()).at("/skus/0/alreadyListed").asBoolean())
                .isTrue();
        response(404, send("GET", MINI + "/products/" + number, null, null, null));

        var other = response(201, send("POST", LISTINGS, first, token, "reuse-first"));
        String otherPath = LISTINGS + "/" + other.get("saleProductNo").asString();
        assertThat(response(409, send("PUT", otherPath, target, token, "occupied-target"))
                .path("reasonCode").asString()).isEqualTo("73000002");
        JsonNode rows = response(200, send("GET", LISTINGS + "?productName=换规格", null, token, null)).get("items");
        assertThat(rows).hasSize(2);
        for (var row : rows) {
            assertThat(row.get("allowedActions").toString()).contains("CHANGE_SKU");
        }

        // 两个不同货架争用同一未占用目标。仅一笔发布，冲突操作不修改原草稿。
        var publish = new HashMap<>(third);
        publish.put("version", 2);
        publish.put("status", "ON_SALE");
        var competing = new HashMap<>(publish);
        competing.put("version", 1);
        var one = client.sendAsync(request("PUT", path, publish, token, "take-1"), HttpResponse.BodyHandlers.ofString());
        var two = client.sendAsync(request("PUT", otherPath, competing, token, "take-2"), HttpResponse.BodyHandlers.ofString());
        assertThat(List.of(one.join().statusCode(), two.join().statusCode())).containsExactlyInAnyOrder(200, 409);
        boolean won = one.join().statusCode() == 200;
        assertThat(response(409, won ? two.join() : one.join()).get("reasonCode").asString()).isEqualTo("73000002");
        String winner = won ? path : otherPath;
        int version = won ? 3 : 2;
        var loser = response(200, send("GET", won ? otherPath : path, null, token, null));
        assertThat(loser.get("version").asInt()).isEqualTo(won ? 1 : 2);
        assertThat(loser.get("skuCode").asString()).isEqualTo((won ? first : second).get("skuCode"));
        assertThat(loser.get("status").asString()).isEqualTo("PENDING");
        var published = response(200, send("GET", winner, null, token, null));
        assertThat(published.get("skuCode").asString()).isEqualTo(third.get("skuCode"));
        assertThat(published.get("status").asString()).isEqualTo("ON_SALE");
        assertThat(published.get("allowedActions").toString()).doesNotContain("CHANGE_SKU");
        assertThat(published.get("firstPublishedAt").asString()).isNotBlank();
        response(200, send("PATCH", winner + "/status", Map.of("version", version, "status", "PENDING"),
                token, "draft-withdraw"));
        var withdrawn = response(200, send("GET", winner, null, token, null));
        assertThat(withdrawn.get("allowedActions").toString()).doesNotContain("CHANGE_SKU");
        var replaceAfterWithdrawal = new HashMap<>(won ? second : first);
        replaceAfterWithdrawal.put("version", version + 1);
        assertThat(response(409, send("PUT", winner, replaceAfterWithdrawal, token, "withdrawn-change"))
                .path("reasonCode").asString()).isEqualTo("73000005");
        var unchanged = new HashMap<>(third);
        unchanged.put("version", version + 1);
        unchanged.put("description", "原规格仍然可编辑");
        response(200, send("PUT", winner, unchanged, token, "ordinary-edit"));
        var ordinary = response(200, send("GET", winner, null, token, null));
        assertThat(ordinary.get("description").asString()).isEqualTo("原规格仍然可编辑");
        assertThat(ordinary.get("firstPublishedAt")).isEqualTo(published.get("firstPublishedAt"));
    }

    private String draftUser(String admin, String code, String... actions) throws Exception {
        var permissions = new ArrayList<>(List.of("onSale"));
        permissions.addAll(List.of(actions));
        var grants = permissions.stream().map(action -> Map.of("code", action, "scope", "ALL")).toList();
        response(201, send("POST", "/api/admin/v1/system/roles",
                Map.of("code", code, "name", code, "enabled", true, "grants", grants), admin, null));
        String password = "T8" + UUID.randomUUID().toString().substring(0, 12);
        response(201, send("POST", "/api/admin/v1/system/accounts", Map.of("username", code, "name", code,
                "password", password, "roles", List.of(code), "units", List.of(1)), admin, null));
        return response(200, send("POST", "/api/admin/v1/auth/login",
                Map.of("username", code, "password", password), null, null)).get("accessToken").asString();
    }

    private Map<String, Object> draftProduct(String token, long categoryId, String name, int pack, String price,
                                            String image) throws Exception {
        var sku = Map.of("specSummary", name, "basePrice", new BigDecimal(price), "piecesPerBox", pack,
                "saleUom", "PIECE", "minSaleQty", 1, "status", "ENABLED");
        var product = response(201, send("POST", ADMIN + "/products",
                Map.of("name", "换规格" + name, "unitName", "件", "categoryId", String.valueOf(categoryId),
                        "enabled", true, "masterStatus", "ACTIVE", "boxRatio", pack, "description", name,
                        "imageKey", image, "skus", List.of(sku)), token, "product-" + pack));
        String code = product.at("/product/code").asString();
        var option = findProduct(response(200, send("GET", SALEABLE, null, token, null)), code);
        return Map.of("productCode", code, "skuCode", option.at("/skus/0/skuCode").asString(),
                "saleUnitMode", "SINGLE", "boxQty", 1, "description", name, "imageFileKeys", List.of(image));
    }

    private void seedCatalog() {
        jdbc.update("""
                INSERT INTO catalog_category (id, code, name, enabled, status, published) VALUES
                    (901, 'QA-CATEGORY', '测试品类', 1, 'ENABLED', 1),
                    (902, 'QA-DISABLED', '停用品类', 0, 'DISABLED', 0)
                """);
        jdbc.update("""
                INSERT INTO catalog_spu (id, code, name, category_code, master_status) VALUES
                    (911, 'QA-PRODUCT', '测试蓝球', 'QA-CATEGORY', 'ACTIVE'),
                    (912, 'QA-PRODUCT-HIDDEN', '不可售商品', 'QA-DISABLED', 'ACTIVE')
                """);
        jdbc.update("""
                INSERT INTO catalog_sku
                    (id, product_code, sku_code, spec_summary, base_price, pieces_per_box, sale_uom, min_sale_qty)
                VALUES
                    (921, 'QA-PRODUCT', 'QA-SKU-BLUE', '蓝色', 10.25, 6, 'BOX', 2),
                    (922, 'QA-PRODUCT', 'QA-SKU-RED', '红色', 12.50, 6, 'BOX', 1),
                    (923, 'QA-PRODUCT-HIDDEN', 'QA-SKU-HIDDEN', '黑色', 18.50, 1, 'PIECE', 1)
                """);
    }

    private void verifyNetSales(String token, String number) throws Exception {
        jdbc.update("UPDATE trade_order SET current_price_version_no=1 WHERE order_no='DD939'");
        jdbc.update("UPDATE trade_order SET status='CANCELLED',paid_at=UTC_TIMESTAMP(6),cancelled_at=UTC_TIMESTAMP(6) WHERE order_no='DD940'");
        jdbc.update("""
                INSERT INTO trade_order
                    (id, order_no, order_type, pay_mode, user_no, goods_amount, payable_amount, status, current_price_version_no)
                VALUES (951, 'DD951', 'CLUB', 'CREDIT', 'QA-MEMBER-01', 102.50, 102.50, 'COMPLETED', 1)
                """);
        jdbc.update("""
                INSERT INTO trade_order_item (id, order_no, sale_product_no, product_code, sku_code, spu_name_snapshot,
                    sku_spec_snapshot, ordered_qty, unit_price, line_payable_amount)
                SELECT 952, 'DD951', sale_product_no, product_code, sku_code, '测试蓝球', '蓝色', 10, 10.25, 102.50
                FROM catalog_listing WHERE sale_product_no=?
                """, number);
        jdbc.update("""
                INSERT INTO finance_return_line(id,order_no,aftersale_no,item_id,price_version_no,return_qty,amount)
                VALUES (961,'DD939','SH1',941,1,2,20.50), (962,'DD939','SH2',941,1,3,30.75),
                       (963,'DD939','SH3',941,1,1,10.25), (964,'DD951','SH4',952,1,4,41.00)
                """);
        jdbc.update("""
                INSERT INTO finance_after_sale_adjustment
                    (id,order_no,aftersale_no,receivable_no,adjust_type,amount,status,refund_no,processed_at)
                VALUES (971,'DD939','SH1','AR1','REFUND_CASH',20.50,'PENDING','TK981',NULL),
                       (972,'DD939','SH2','AR1','REFUND_CASH',30.75,'PENDING','TK982',NULL),
                       (973,'DD939','SH3','AR1','REFUND_CASH',10.25,'PENDING','TK983',NULL),
                       (974,'DD951','SH4','AR2','REDUCE_RECEIVABLE',41.00,'COMPLETED',NULL,UTC_TIMESTAMP(6))
                """);
        jdbc.update("""
                INSERT INTO finance_refund_txn(id,refund_no,payment_txn_no,order_no,aftersale_no,channel,refund_amount,reason,status)
                VALUES (981,'TK981','ZF1','DD939','SH1','WECHAT',20.50,'测试退款','PROCESSING'),
                       (982,'TK982','ZF1','DD939','SH2','WECHAT',30.75,'测试退款','FAILED'),
                       (983,'TK983','ZF1','DD939','SH3','WECHAT',10.25,'测试退款','PENDING')
                """);
        var list = response(200, send("GET", LISTINGS + "?supplierCode=QA-SUPPLY-01", null, token, null)).at("/items/0");
        assertThat(list.get("totalSalesQuantity").asLong()).isEqualTo(37);
        assertThat(list.get("netSalesQuantity").asLong()).isEqualTo(33);
        jdbc.update("UPDATE finance_after_sale_adjustment SET status='COMPLETED',processed_at=UTC_TIMESTAMP(6) WHERE id=971");
        // 退款生效以数据库当前时刻为准。将已到账与未来回执明确置于时间边界两侧，避免依赖容器瞬时时钟误差。
        jdbc.update("UPDATE finance_refund_txn SET status='SUCCEEDED',channel_refund_no='WX-981',refunded_at=UTC_TIMESTAMP(6)+INTERVAL 1 DAY WHERE id=981");
        assertThat(response(200, send("GET", LISTINGS + "/" + number, null, token, null))
                .get("netSalesQuantity").asLong()).isEqualTo(33);
        jdbc.update("UPDATE finance_refund_txn SET refunded_at=UTC_TIMESTAMP(6)-INTERVAL 1 MINUTE WHERE id=981");
        var detail = response(200, send("GET", LISTINGS + "/" + number, null, token, null));
        assertThat(detail.get("totalSalesQuantity").asLong()).isEqualTo(37);
        assertThat(detail.get("netSalesQuantity").asLong()).isEqualTo(31);
    }

    private void seedOperations(String saleProductNo) {
        jdbc.update("""
                INSERT INTO supply_supplier (id, supplier_code, name)
                VALUES (931, 'QA-SUPPLY-01', '联调台球器材供应商')
                """);
        jdbc.update("UPDATE catalog_spu SET supplier_code = 'QA-SUPPLY-01' WHERE code = 'QA-PRODUCT'");
        jdbc.update("""
                INSERT INTO supply_supplier_offer (id, supplier_id, spu_id, sku_id, supply_price, quote_unit, valid_to)
                VALUES (932, 931, 911, NULL, 7.50, '件', NULL), (933, 931, 911, 921, 6.35, '件', NULL),
                       (934, 931, 911, 921, 5.00, '件', '2000-01-01')
                """);
        jdbc.update("""
                INSERT INTO supply_warehouse (id, warehouse_code, name, iam_unit_id, status, deleted)
                VALUES (935, 'QA-WH-01', '联调仓一', 935, 'ENABLED', 0),
                       (936, 'QA-WH-02', '联调仓二', 936, 'DISABLED', 0),
                       (943, 'QA-WH-03', '已删除仓', 943, 'ENABLED', 1),
                       (944, 'QA-WH-04', '库存已删除仓', 944, 'ENABLED', 0)
                """);
        jdbc.update("""
                INSERT INTO supply_warehouse_inventory
                    (id, warehouse_id, sku_id, available_qty, safety_stock_qty, deleted)
                VALUES (937, 935, 921, 4, 5, 0), (938, 936, 921, 100, 20, 0),
                       (945, 943, 921, 200, 30, 0), (946, 944, 921, 300, 40, 1)
                """);
        jdbc.update("""
                INSERT INTO trade_order
                    (id, order_no, order_type, pay_mode, user_no, goods_amount, payable_amount, status)
                VALUES (939, 'DD939', 'PERSONAL', 'CASH', 'QA-MEMBER-01', 276.75, 276.75, 'COMPLETED'),
                       (940, 'DD940', 'PERSONAL', 'CASH', 'QA-MEMBER-01', 92.25, 92.25, 'PENDING_PAY')
                """);
        jdbc.update("""
                INSERT INTO trade_order_item (id, order_no, sale_product_no, product_code, sku_code, spu_name_snapshot,
                    sku_spec_snapshot, ordered_qty, unit_price, line_payable_amount)
                SELECT 941, 'DD939', sale_product_no, product_code, sku_code, '测试蓝球', '蓝色', 27, 10.25, 276.75
                FROM catalog_listing WHERE sale_product_no = ?
                UNION ALL
                SELECT 942, 'DD940', sale_product_no, product_code, sku_code, '测试蓝球', '蓝色', 9, 10.25, 92.25
                FROM catalog_listing WHERE sale_product_no = ?
                """, saleProductNo, saleProductNo);
    }

    private JsonNode response(int status, HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        return json.readTree(response.body());
    }

    private HttpResponse<String> send(
            String method, String path, Object body, String token, String key) throws Exception {
        return client.send(request(method, path, body, token, key), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest request(String method, String path, Object body, String token, String key) {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        if (body != null) {
            request.header("Content-Type", "application/json");
        }
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        return request.build();
    }
}
