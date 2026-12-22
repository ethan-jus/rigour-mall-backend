package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rigour.mall.catalog.api.ListingCatalog;
import com.rigour.mall.catalog.api.dto.Actions;
import com.rigour.mall.catalog.api.dto.ListingImportPatch;
import com.rigour.mall.catalog.api.enums.SaleUnitMode;
import com.rigour.mall.foundation.BizException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Testcontainers
@ActiveProfiles("local")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CatalogListingImportWorkflowTest {
    @Container
    static final MySQLContainer mysql = new MySQLContainer("mysql:8.4.13.1");

    @Container
    static final GenericContainer<?> redis =
            new GenericContainer<>("redis:8.2.11").withExposedPorts(6379);

    private static final String PASSWORD = UUID.randomUUID().toString();
    private static final String CATALOG = "/api/admin/v1/catalog";
    private static final String LISTINGS = CATALOG + "/listings";
    private static final String XLS = "application/vnd.ms-excel";
    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", mysql::getJdbcUrl);
        properties.add("spring.datasource.username", mysql::getUsername);
        properties.add("spring.datasource.password", mysql::getPassword);
        properties.add("spring.data.redis.host", redis::getHost);
        properties.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
        properties.add("spring.flyway.enabled", () -> "true");
        properties.add("mall.dev.username", () -> "import-tester");
        properties.add("mall.dev.password", () -> PASSWORD);
    }

    @LocalServerPort int port;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired ListingCatalog catalog;
    private final HttpClient client = HttpClient.newHttpClient();

    @Test
    void importsWithDurableReplayAndDeletesOnlyNeverPublishedDrafts() throws Exception {
        seedCatalog();
        String token = response(200, send("POST", "/api/admin/v1/auth/login",
                Map.of("username", "import-tester", "password", PASSWORD), null, null)).get("accessToken").asString();

        var template = client.send(request(LISTINGS + "/import-template", token).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertThat(template.statusCode()).isEqualTo(200);
        assertThat(template.headers().firstValue("Content-Type")).contains(XLS);
        assertThat(template.headers().firstValue("Content-Disposition")).hasValueSatisfying(value ->
                assertThat(value).contains("attachment", "-%E5%AF%BC%E5%85%A5%E6%A8%A1%E6%9D%BF.xls"));
        // 下载旧模板后模拟运营调整字典名称，历史表格和最新名称须在同一次导入中都可识别。
        jdbc.update("""
                UPDATE sys_dict_item SET item_label = CASE id
                    WHEN 12001 THEN '正在售卖' WHEN 12003 THEN '尚未上架'
                    WHEN 12101 THEN '公开展示' WHEN 12202 THEN '按整箱销售' END
                WHERE id IN (12001, 12003, 12101, 12202)
                """);
        byte[] legacy = legacyTemplate();
        byte[] initial = fill(legacy, List.of(
                List.of("IMPORT-SKU-A", "SINGLE", "1", "原始描述", "catalog/test-a.png", "", ""),
                List.of("IMPORT-SKU-A", "SINGLE", "1", "重复描述", "catalog/test-a.png", "", ""),
                List.of("MISSING-SKU", "SINGLE", "1", "不存在", "catalog/test-missing.png", "", ""),
                // 跳过重复时首条候选的版本无效，允许紧接着的首条有效草稿正常建档。
                List.of("IMPORT-SKU-C", "按整箱销售", "6", "失效版本", "catalog/test-c.png", "尚未上架", "9"),
                List.of("IMPORT-SKU-C", "按整箱销售", "6", "待删除", "catalog/test-c.png", "尚未上架", "")));
        JsonNode imported = response(200, upload(token, initial, "CREATE_ONLY", "SKIP", "batch-initial"));
        assertThat(imported.get("createdCount").asInt()).isEqualTo(2);
        assertThat(imported.get("updatedCount").asInt()).isZero();
        assertThat(imported.get("skippedCount").asInt()).isEqualTo(1);
        assertThat(imported.get("failedCount").asInt()).isEqualTo(2);
        assertThat(imported.at("/errors/1/rowNumber").asInt()).isEqualTo(5);
        assertThat(imported.at("/errors/1/message").asString()).contains("指定版本的货架已不存在");
        assertThat(imported.get("errors").get(0).get("rowNumber").asInt()).isEqualTo(4);
        assertThat(response(200, upload(token, initial, "CREATE_ONLY", "SKIP", "batch-initial"))).isEqualTo(imported);
        assertThat(response(409, upload(token, initial, "CREATE_ONLY", "OVERWRITE", "batch-initial"))
                .get("code").asString()).isEqualTo("STATE_CONFLICT");

        String listed = number("IMPORT-SKU-A");
        String draft = number("IMPORT-SKU-C");
        assertThat(listed).isNotEqualTo(draft);
        for (var number : List.of(listed, draft)) {
            assertThat(number).matches("ZS[1-9][0-9]{0,18}").isEqualTo(jdbc.queryForObject(
                    "SELECT CONCAT('ZS',id) FROM catalog_listing WHERE sale_product_no=?", String.class, number));
        }
        assertThat(jdbc.queryForObject("SELECT description FROM catalog_listing WHERE sale_product_no = ?",
                String.class, listed)).isEqualTo("原始描述");
        JsonNode candidates = response(200, send("GET", CATALOG + "/products/options?scene=PROMOTION",
                null, token, null));
        assertThat(candidates.get("items")).hasSize(3);
        assertThat(response(200, send("GET", CATALOG + "/products/options?scene=LISTING", null, token, null))
                .get("items")).hasSize(1);

        byte[] stale = fill(legacy, List.of(
                List.of("IMPORT-SKU-A", "CASE", "12", "版本错误", "catalog/test-a.png", "", "99"),
                List.of("IMPORT-SKU-B", "SINGLE", "1", "稳定新增", "catalog/test-b.png", "", "")));
        JsonNode partial = response(200, upload(token, stale, "CREATE_OR_UPDATE", "OVERWRITE", "batch-stale"));
        assertThat(partial.get("createdCount").asInt()).isEqualTo(1);
        assertThat(partial.get("failedCount").asInt()).isEqualTo(1);
        assertThat(partial.get("errors").get(0).get("rowNumber").asInt()).isEqualTo(2);

        byte[] updated = fill(legacy, List.of(
                List.of("IMPORT-SKU-A", "CASE", "12", "更新后", "catalog/test-a-v2.png", "", "1")));
        JsonNode overwritten = response(200, upload(token, updated, "CREATE_OR_UPDATE", "OVERWRITE", "batch-update"));
        assertThat(overwritten.get("updatedCount").asInt()).isEqualTo(1);
        assertThat(response(200, upload(token, updated, "CREATE_OR_UPDATE", "OVERWRITE", "batch-update")))
                .isEqualTo(overwritten);
        JsonNode after = response(200, send("GET", LISTINGS + "/" + listed, null, token, null));
        assertThat(after.get("version").asLong()).isEqualTo(2);
        assertThat(after.get("description").asString()).isEqualTo("更新后");
        assertThat(after.get("allowedActions").toString()).contains("DELETE");

        String statusPath = LISTINGS + "/" + listed + "/status";
        response(200, send("PATCH", statusPath, Map.of("status", "ON_SALE", "version", 2),
                token, "batch-publish"));
        response(200, send("PATCH", statusPath, Map.of("status", "PENDING", "version", 3),
                token, "batch-unpublish"));
        // 取消发布即下架，保留发布时间也不能从原链接查看。
        assertThat(response(404, send("GET", "/api/mini/v1/catalog/products/" + listed, null, null, null))
                .get("detail").asString()).contains("已下架", "重新选择");
        assertThat(response(409, send("DELETE", LISTINGS + "/" + listed + "?version=4", null, token, "delete-history"))
                .get("code").asString()).isEqualTo("LISTING_NOT_DELETABLE");

        String previousDraft = "SAL-1797232514125-2";
        jdbc.update("UPDATE catalog_listing SET previous_sale_product_no = ? WHERE sale_product_no = ?", previousDraft, draft);
        String deletePath = LISTINGS + "/" + draft + "?version=1";
        assertThat(send("DELETE", LISTINGS + "/" + previousDraft + "?version=1",
                null, token, "delete-draft").statusCode()).isEqualTo(204);
        assertThat(send("DELETE", deletePath, null, token, "delete-draft").statusCode()).isEqualTo(204);
        assertThat(send("GET", LISTINGS + "/" + draft, null, token, null).statusCode()).isEqualTo(404);
        response(404, send("GET", "/api/mini/v1/catalog/products/" + draft, null, null, null));
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM catalog_listing_image WHERE sale_product_no = ? AND deleted = 1",
                Long.class, draft)).isEqualTo(1);
        // 上传旧版覆盖文件时原草稿已被删除，不能套用旧版本和图文重新生成货架。
        byte[] orphan = fill(legacy, List.of(
                List.of("IMPORT-SKU-C", "CASE", "6", "已删草稿", "catalog/test-c.png", "", "1")));
        var orphanResult = response(200, upload(token, orphan, "CREATE_OR_UPDATE", "OVERWRITE", "missing-original"));
        assertThat(orphanResult.get("createdCount").asInt()).isZero();
        assertThat(orphanResult.get("failedCount").asInt()).isOne();
        assertThat(orphanResult.at("/errors/0/message").asString()).contains("当前版本");
        byte[] recreate = fill(legacy, List.of(
                List.of("IMPORT-SKU-C", "CASE", "6", "重新上架", "catalog/test-c.png", "", "")));
        assertThat(response(200, upload(token, recreate, "CREATE_ONLY", "SKIP", "batch-recreate"))
                .get("createdCount").asInt()).isEqualTo(1);
        assertThat(number("IMPORT-SKU-C")).isNotEqualTo(draft);

        assertThat(send("DELETE", deletePath, null, token, null).statusCode()).isEqualTo(400);
        JsonNode openApi = response(200, send("GET", "/v3/api-docs", null, null, null));
        var paths = openApi.get("paths");
        assertThat(paths.get(LISTINGS + "/{saleProductNo}").get("delete").get("responses").propertyNames())
                .contains("204");
        assertThat(paths.get(LISTINGS + "/imports").get("post").get("operationId").asString())
                .isEqualTo("catalogAdminSubmitListingImport");
        assertPrototypeTemplateAndImport(token, template.body());
        // 专员有批量导入和覆盖编辑权限，没有单条新增和发布权限。
        String editor = loginImportEditor();
        assertThat(client.send(request(LISTINGS + "/import-template", editor).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray()).statusCode()).isEqualTo(200);
        assertCsvImport(editor);
        assertTenColumnOverwrite(token, editor);
    }

    private void assertCsvImport(String token) throws Exception {
        String header = "\uFEFF商品名称,品类,售卖价格,成本价,单位,供应商名称,库存,累计销量,商品状态,发布状态\r\n";
        String row = "PROTOTYPE-SKU-C,台呢,999,299,卷,\"瑞森,纺织\",88,99,待发布,FALSE\r\n";
        byte[] csv = (header + row + row + "未知商品\r\n").getBytes(StandardCharsets.UTF_8);
        var wrongType = response(400, upload(token, csv, "CREATE_ONLY", "SKIP", "csv-bad-extension", "test.xls", XLS));
        assertThat(wrongType.at("/errors/0/field").asString()).isEqualTo("file");
        assertThat(wrongType.get("reason").asString()).isEqualTo("LISTING_IMPORT_TEMPLATE_INVALID");
        assertThat(wrongType.get("reasonCode").isString()).isTrue();
        assertThat(wrongType.get("reasonCode").asString()).isEqualTo("73000081");
        assertThat(wrongType.get("detail").asString()).contains("在售商品模板");
        var wrongMode = response(400, upload(token, csv, "UNKNOWN", "SKIP", "csv-bad-mode", "test.csv", "text/csv"));
        assertThat(wrongMode.at("/errors/0/field").asString()).isEqualTo("importMode");
        assertThat(wrongMode.get("detail").asString()).contains("仅新增", "新增并更新");
        var wrongStrategy = response(400, upload(token, csv, "CREATE_ONLY", "UNKNOWN", "csv-bad-strategy", "test.csv", "text/csv"));
        assertThat(wrongStrategy.at("/errors/0/field").asString()).isEqualTo("duplicateStrategy");
        assertThat(wrongStrategy.get("detail").asString()).contains("跳过", "覆盖");
        var result = response(200, upload(token, csv, "CREATE_ONLY", "SKIP", "csv-import", "test.csv", "text/csv"));
        assertThat(result.get("createdCount").asInt()).isOne();
        assertThat(result.get("skippedCount").asInt()).isOne();
        assertThat(result.get("failedCount").asInt()).isOne();
        assertThat(result.get("errors").get(0).get("rowNumber").asInt()).isEqualTo(4);
        assertThat(response(200, upload(token, csv, "CREATE_ONLY", "SKIP", "csv-import", "test.csv", "text/csv")))
                .isEqualTo(result);
        String path = LISTINGS + "/" + number("PROTOTYPE-SKU-C");
        var listing = response(200, send("GET", path, null, token, null));
        assertThat(listing.get("status").asString()).isEqualTo("PENDING");
        assertThat(listing.get("baseSalePrice").decimalValue()).isEqualByComparingTo("90.00");
        assertThat(listing.get("stockQuantity").isNull()).isTrue();
    }

    private void assertPrototypeTemplateAndImport(String token, byte[] template) throws Exception {
        jdbc.update("""
                INSERT INTO catalog_spu (id, code, name, category_code, unit_name, master_status)
                VALUES (812, 'PROTOTYPE-SPU-A', '唯一导入名称', 'IMPORT-CAT', '卷', 'ACTIVE'),
                       (813, 'PROTOTYPE-SPU-B', '另一个唯一名称', 'IMPORT-CAT', '卷', 'ACTIVE'),
                       (814, 'PROTOTYPE-SPU-C', 'prototype-sku-b', 'IMPORT-CAT', '卷', 'ACTIVE')
                """);
        jdbc.update("""
                INSERT INTO catalog_sku (id, product_code, sku_code, spec_summary, base_price, pieces_per_box)
                VALUES (824, 'PROTOTYPE-SPU-A', 'PROTOTYPE-SKU-A', '规格 A', 75.25, 8),
                       (825, 'PROTOTYPE-SPU-B', 'PROTOTYPE-SKU-B', '规格 B', 88.00, 12),
                       (826, 'PROTOTYPE-SPU-C', 'PROTOTYPE-SKU-C', '名称等于另一个 SKU', 90.00, 9)
                """);
        byte[] ready;
        try (var workbook = WorkbookFactory.create(new ByteArrayInputStream(template));
                var output = new ByteArrayOutputStream()) {
            assertThat(workbook).isInstanceOf(HSSFWorkbook.class);
            assertThat(workbook.getNumberOfSheets()).isEqualTo(1);
            var sheet = workbook.getSheet("在售商品-导入模板");
            var header = sheet.getRow(0);
            assertThat(java.util.stream.IntStream.range(0, header.getLastCellNum())
                    .mapToObj(index -> header.getCell(index).getStringCellValue()).toList()).containsExactly(
                    "商品名称", "品类", "售卖价格", "成本价", "单位", "供应商名称", "库存", "累计销量", "商品状态", "发布状态");
            assertThat(sheet.getPhysicalNumberOfRows()).isEqualTo(2);
            var nameColumn = sheet.getColumnStyle(0);
            assertThat(nameColumn.getDataFormatString()).isEqualTo("@");
            assertThat(nameColumn.getBorderBottom()).isEqualTo(BorderStyle.NONE);
            assertThat(nameColumn.getBorderTop()).isEqualTo(BorderStyle.NONE);
            assertThat(nameColumn.getBorderLeft()).isEqualTo(BorderStyle.NONE);
            assertThat(nameColumn.getBorderRight()).isEqualTo(BorderStyle.NONE);
            var example = sheet.getRow(1);
            for (var cell : header) {
                var style = cell.getCellStyle();
                assertThat(style.getAlignment()).isEqualTo(HorizontalAlignment.CENTER);
                assertThat(style.getFillPattern()).isEqualTo(FillPatternType.NO_FILL);
                assertThat(workbook.getFontAt(style.getFontIndex()).getBold()).isTrue();
                assertThat(style.getBorderBottom()).isEqualTo(BorderStyle.THIN);
                assertThat(example.getCell(cell.getColumnIndex()).getCellStyle().getBorderBottom())
                        .isEqualTo(BorderStyle.THIN);
            }
            assertThat(example.getCell(0).getStringCellValue()).isEqualTo("（示例行，导入前请删除）");
            assertThat(example.getCell(1).getStringCellValue()).isEqualTo("台呢 / 台布");
            assertThat(example.getCell(2).getNumericCellValue()).isEqualTo(1280);
            assertThat(example.getCell(3).getNumericCellValue()).isEqualTo(680);
            assertThat(example.getCell(4).getStringCellValue()).isEqualTo("卷");
            assertThat(example.getCell(5).getStringCellValue()).isEqualTo("瑞森纺织");
            assertThat(example.getCell(6).getNumericCellValue()).isEqualTo(4);
            assertThat(example.getCell(7).getNumericCellValue()).isEqualTo(307);
            assertThat(example.getCell(8).getStringCellValue()).isEqualTo("待发布");
            assertThat(example.getCell(9).getCellType()).isEqualTo(CellType.STRING);
            assertThat(example.getCell(9).getStringCellValue()).isEqualTo("待发布");

            var byName = sheet.createRow(2);
            byName.createCell(0).setCellValue("唯一导入名称");
            byName.createCell(1).setCellValue("不覆盖真实品类");
            byName.createCell(2).setCellValue(999);
            byName.createCell(5).setCellValue("不覆盖供应商");
            byName.createCell(6).setCellValue(999);
            byName.createCell(8).setCellValue("待发布");
            byName.createCell(9).setCellValue(false);
            sheet.createRow(3).createCell(0).setCellValue("导入商品");
            sheet.createRow(4).createCell(0).setCellValue("IMPORT-SKU-A");
            var publishing = sheet.createRow(5);
            publishing.createCell(0).setCellValue("SKU:PROTOTYPE-SKU-B");
            publishing.createCell(8).setCellValue("在售");
            publishing.createCell(9).setCellValue(true);
            sheet.createRow(6).createCell(0).setCellValue("SKU:prototype-sku-b");
            sheet.createRow(7).createCell(0).setCellValue("不存在的商品");
            workbook.write(output);
            ready = output.toByteArray();
        }
        var response = response(200, upload(token, ready, "CREATE_OR_UPDATE", "OVERWRITE", "prototype-ten", "test.xls", XLS));
        assertThat(response.get("createdCount").asInt()).isEqualTo(2);
        assertThat(response.get("updatedCount").asInt()).isZero();
        assertThat(response.get("skippedCount").asInt()).isEqualTo(1);
        assertThat(response.get("failedCount").asInt()).isEqualTo(3);
        assertThat(response.get("errors").get(0).get("rowNumber").asInt()).isEqualTo(4);
        assertThat(response.get("errors").get(0).get("message").asString()).contains("多个启用规格");
        assertThat(response.get("errors").get(1).get("rowNumber").asInt()).isEqualTo(6);
        assertThat(response.get("errors").get(1).get("message").asString()).contains("补齐图片和描述");
        assertThat(response.get("errors").get(2).get("rowNumber").asInt()).isEqualTo(8);
        assertThat(response.get("errors").get(2).get("message").asString()).contains("未匹配到启用");
        assertThat(number("PROTOTYPE-SKU-B")).isNotBlank();
        // C 的名称等于 B 的规格编码。歧义旧表禁止覆盖 B，也不能新增 C。
        var conflict = importCsv(token, csv("prototype-sku-b,,,,整箱,,,,待发布,FALSE"),
                "CREATE_OR_UPDATE", "OVERWRITE", "ambiguous-name-code");
        assertThat(conflict.get("failedCount").asInt()).isOne();
        assertThat(conflict.at("/errors/0/message").asString()).contains("SKU:");
        assertThat(jdbc.queryForObject("SELECT version FROM catalog_listing WHERE sku_code='PROTOTYPE-SKU-B'",
                Long.class)).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM catalog_listing WHERE sku_code = 'PROTOTYPE-SKU-C'",
                Integer.class)).isZero();
        // 已导出 C 的旧表中只有其名称，停用 C 后也不能静默改写同名的在售 B。
        String status = CATALOG + "/products/814/status";
        response(200, send("PUT", status, Map.of("enabled", false, "version", 1), token, null));
        var stale = importCsv(token, csv("prototype-sku-b,,,,整箱,,,,待发布,FALSE"),
                "CREATE_OR_UPDATE", "OVERWRITE", "disabled-name-code");
        assertThat(stale.get("updatedCount").asInt()).isZero();
        assertThat(stale.get("failedCount").asInt()).isOne();
        assertThat(stale.at("/errors/0/message").asString()).contains("SKU:");
        assertThat(jdbc.queryForObject("SELECT version FROM catalog_listing WHERE sku_code='PROTOTYPE-SKU-B'",
                Long.class)).isOne();
        var explicit = catalog.resolveImportSkus(List.of("SKU:PROTOTYPE-SKU-B", "PROTOTYPE-SKU-C"));
        assertThat(explicit.get("SKU:PROTOTYPE-SKU-B").skuCode()).isEqualTo("PROTOTYPE-SKU-B");
        assertThat(explicit).doesNotContainKey("PROTOTYPE-SKU-C");
        response(200, send("PUT", status, Map.of("enabled", true, "version", 2), token, null));
        assertThat(response(200, upload(token, ready, "CREATE_OR_UPDATE", "OVERWRITE", "prototype-ten", "test.xls", XLS)))
                .isEqualTo(response);

        String listing = number("PROTOTYPE-SKU-A");
        var draft = response(200, send("GET", LISTINGS + "/" + listing, null, token, null));
        assertThat(draft.get("status").asString()).isEqualTo("PENDING");
        assertThat(draft.get("categoryName").asString()).isEqualTo("导入品类");
        assertThat(draft.get("baseSalePrice").decimalValue()).isEqualByComparingTo("75.25");
        assertThat(draft.get("casePackQty").asInt()).isEqualTo(8);
        assertThat(draft.get("description").asString()).isEmpty();
        assertThat(draft.get("images").size()).isZero();
        assertThat(draft.get("supplierName").isNull()).isTrue();
        assertThat(draft.get("stockQuantity").isNull()).isTrue();
        var rejectedPublish = response(409, send("PATCH", LISTINGS + "/" + listing + "/status",
                Map.of("status", "ON_SALE", "version", 1), token, "prototype-no-images"));
        assertThat(rejectedPublish.get("detail").asString()).contains("商品描述", "在售商品图片");

        String path = LISTINGS + "/" + listing;
        var body = Map.of("saleUnitMode", "SINGLE", "boxQty", 1, "casePackQty", 9,
                "description", "赛事台呢，每箱 9 卷", "imageFileKeys", List.of(), "version", 1);
        var saved = response(200, send("PUT", path, body, token, "edit-imported-draft"));
        assertThat(saved.get("version").asLong()).isEqualTo(2);
        assertThat(response(200, send("PUT", path, body, token, "edit-imported-draft"))).isEqualTo(saved);
        var reread = response(200, send("GET", path, null, token, null));
        assertThat(reread.get("casePackQty").asInt()).isEqualTo(9);
        assertThat(reread.get("description").asString()).isEqualTo("赛事台呢，每箱 9 卷");
        assertThat(reread.get("images").size()).isZero();
        response(400, send("PUT", path, Map.of("saleUnitMode", "SINGLE", "boxQty", 1, "status", "ON_SALE",
                "description", "赛事台呢", "imageFileKeys", List.of(), "version", 2), token, "no-image-publish"));
        response(409, send("PATCH", path + "/status", Map.of("status", "ON_SALE", "version", 2),
                token, "no-image-status"));
        response(400, send("PUT", LISTINGS + "/" + number("IMPORT-SKU-B"), body, token, "reject-empty-gallery"));

        // 无图草稿可覆盖描述和箱规，已有图集不能通过导入清空。
        byte[] edits = fill(legacyTemplate(), List.of(
                List.of("PROTOTYPE-SKU-A", "SINGLE", "12", "首行箱规", "", "待发布", "2"),
                List.of("PROTOTYPE-SKU-A", "SINGLE", "16", "末行箱规", "", "待发布", "2"),
                List.of("IMPORT-SKU-B", "SINGLE", "1", "已有图片", "", "", "1")));
        var skip = response(200, upload(token, edits, "CREATE_ONLY", "OVERWRITE", "skip-existing-drafts"));
        assertThat(skip.get("skippedCount").asInt()).isEqualTo(3);
        assertThat(skip.get("failedCount").asInt()).isZero();
        var update = response(200, upload(token, edits, "CREATE_OR_UPDATE", "OVERWRITE", "update-drafts"));
        assertThat(update.get("updatedCount").asInt()).isEqualTo(1);
        assertThat(update.get("skippedCount").asInt()).isEqualTo(1);
        assertThat(update.get("failedCount").asInt()).isEqualTo(1);
        assertThat(update.get("errors").get(0).get("message").asString()).contains("效果图");
        var updatedDraft = response(200, send("GET", path, null, token, null));
        assertThat(updatedDraft.get("casePackQty").asInt()).isEqualTo(16);
        assertThat(updatedDraft.get("version").asLong()).isEqualTo(3);
        assertThat(updatedDraft.get("description").asString()).isEqualTo("末行箱规");
        assertThat(updatedDraft.get("images").size()).isZero();
    }

    private void assertTenColumnOverwrite(String token, String editor) throws Exception {
        String path = LISTINGS + "/" + number("IMPORT-SKU-B");
        var before = response(200, send("GET", path, null, token, null));
        var snapshot = catalog.resolveImportSkus(List.of("IMPORT-SKU-B")).get("IMPORT-SKU-B");
        assertThat(snapshot.saleProductNo()).isEqualTo(before.get("saleProductNo").asString());
        assertThat(snapshot.version()).isEqualTo(before.get("version").asLong());
        byte[] changes = csv("IMPORT-SKU-B,,,,单个,,,,,",
                "IMPORT-SKU-B,假品类,999,321,按整箱销售,假供应商,200,101,正在售卖,公开展示",
                "PROTOTYPE-SKU-A,,,,整箱,,,,在售,TRUE",
                "SKU:PROTOTYPE-SKU-B,,,,整箱,,,,待发布,FALSE",
                // 末行字段合法但状态不允许。该行报错时按倒序继续寻找本 SKU 最后一条有效行。
                "IMPORT-SKU-B,,,,单个,,,,停售,FALSE");
        assertThat(importCsv(token, changes, "CREATE_ONLY", "OVERWRITE", "ten-create-only")
                .get("skippedCount").asInt()).isEqualTo(5);
        assertThat(importCsv(token, changes, "CREATE_OR_UPDATE", "SKIP", "ten-skip")
                .get("skippedCount").asInt()).isEqualTo(5);

        // 能编辑并导入的员工仍须单独取得发布权限，单位与状态必须同时被拒绝。
        var denied = importCsv(editor, csv("IMPORT-SKU-B,,,,整箱,,,,在售,TRUE"),
                "CREATE_OR_UPDATE", "OVERWRITE", "ten-denied");
        assertThat(denied.get("failedCount").asInt()).isOne();
        assertThat(denied.at("/errors/0/message").asString()).contains("权限");
        assertThat(response(200, send("GET", path, null, token, null))).isEqualTo(before);

        // 规格在导入前已失效。仅改单位或描述也不能绕过启用、起订和计价条件。
        jdbc.update("UPDATE catalog_sku SET min_sale_qty=0 WHERE sku_code='IMPORT-SKU-B'");
        var brokenCsv = importCsv(token, csv("IMPORT-SKU-B,,,,整箱,,,,,"),
                "CREATE_OR_UPDATE", "OVERWRITE", "reject-invalid-sku");
        assertThat(brokenCsv.get("failedCount").asInt()).isOne();
        assertThat(brokenCsv.get("updatedCount").asInt()).isZero();
        var brokenExcel = fill(legacyTemplate(), List.of(
                List.of("IMPORT-SKU-B", "CASE", "12", "不应生效", "catalog/test-b.png", "", "1")));
        var failedExcel = response(200, upload(token, brokenExcel, "CREATE_OR_UPDATE", "OVERWRITE", "reject-invalid-update"));
        assertThat(failedExcel.get("failedCount").asInt()).isOne();
        assertThat(failedExcel.get("updatedCount").asInt()).isZero();
        jdbc.update("UPDATE catalog_sku SET min_sale_qty=? WHERE sku_code='IMPORT-SKU-B'", before.get("minSaleQty").asInt());
        assertThat(response(200, send("GET", path, null, token, null))).isEqualTo(before);

        var result = importCsv(token, changes, "CREATE_OR_UPDATE", "OVERWRITE", "ten-overwrite");
        assertThat(result.get("updatedCount").asInt()).isEqualTo(2);
        assertThat(result.get("skippedCount").asInt()).isOne();
        assertThat(result.get("failedCount").asInt()).isEqualTo(2);
        assertThat(result.at("/errors/1/rowNumber").asInt()).isEqualTo(6);
        assertThat(result.at("/errors/1/message").asString()).contains("只有在售商品");
        assertThat(result.at("/errors/0/rowNumber").asInt()).isEqualTo(4);
        assertThat(result.at("/errors/0/message").asString()).contains("在售商品图片");
        assertThat(importCsv(token, changes, "CREATE_OR_UPDATE", "OVERWRITE", "ten-overwrite")).isEqualTo(result);
        var updated = response(200, send("GET", path, null, token, null));
        assertThat(updated.get("version").asLong()).isEqualTo(snapshot.version() + 1);
        assertThat(updated.get("saleUnitMode").asString()).isEqualTo("CASE");
        assertThat(updated.get("boxQty").asInt()).isEqualTo(6);
        assertThat(updated.get("status").asString()).isEqualTo("ON_SALE");
        assertThat(updated.get("firstPublishedAt").isNull()).isFalse();
        for (String field : List.of("saleProductNo", "productCode", "skuCode", "categoryName", "baseSalePrice",
                "supplierName", "costPrice", "stockQuantity", "totalSalesQuantity", "description", "images",
                "baseUnit", "casePackQty")) {
            assertThat(updated.get(field)).as(field).isEqualTo(before.get(field));
        }
        // 保留批量匹配时的旧版本模拟另一操作员抢先提交，禁止覆盖新版本及其图集。
        assertThatThrownBy(() -> catalog.importPrototypeRow(1, snapshot,
                new ListingImportPatch("IMPORT-SKU-B", SaleUnitMode.SINGLE, null, null),
                new Actions(true, true, false))).isInstanceOf(BizException.class).hasMessageContaining("已被更新");
        var noChange = importCsv(token, csv("IMPORT-SKU-B,,,,件,,,,,"), "CREATE_OR_UPDATE", "OVERWRITE", "ten-same");
        assertThat(noChange.get("skippedCount").asInt()).isOne();
        assertThat(response(200, send("GET", path, null, token, null))).isEqualTo(updated);
        String draftPath = LISTINGS + "/" + number("PROTOTYPE-SKU-A");
        var draft = response(200, send("GET", draftPath, null, token, null));
        assertThat(draft.get("version").asLong()).isEqualTo(3);
        assertThat(draft.get("saleUnitMode").asString()).isEqualTo("SINGLE");
        assertThat(draft.get("casePackQty").asInt()).isEqualTo(16);
        assertThat(draft.get("status").asString()).isEqualTo("PENDING");

        // 同一解析逻辑覆盖 XLSX 的布尔发布状态、已有货架按商品名定位、独立箱规和停售时间。
        try (var book = new XSSFWorkbook(); var bytes = new ByteArrayOutputStream()) {
            var sheet = book.createSheet("在售商品-导入模板");
            var header = sheet.createRow(0);
            int column = 0;
            for (String label : "商品名称,品类,售卖价格,成本价,单位,供应商名称,库存,累计销量,商品状态,发布状态".split(",")) {
                header.createCell(column++).setCellValue(label);
            }
            var stop = sheet.createRow(1);
            stop.createCell(0).setCellValue("IMPORT-SKU-B");
            stop.createCell(8).setCellValue("停售");
            stop.createCell(9).setCellValue(false);
            var box = sheet.createRow(2);
            box.createCell(0).setCellValue("唯一导入名称");
            box.createCell(4).setCellValue("整箱");
            book.write(bytes);
            var saved = response(200, upload(token, bytes.toByteArray(), "CREATE_OR_UPDATE", "OVERWRITE", "ten-xlsx"));
            assertThat(saved.get("updatedCount").asInt()).isEqualTo(2);
        }
        var stopped = response(200, send("GET", path, null, token, null));
        assertThat(stopped.get("status").asString()).isEqualTo("OFF_SHELF");
        assertThat(stopped.get("offShelfAt").isNull()).isFalse();
        assertThat(stopped.get("saleUnitMode").asString()).isEqualTo("CASE");
        var boxed = response(200, send("GET", draftPath, null, token, null));
        assertThat(boxed.get("boxQty").asInt()).isEqualTo(16);
        assertThat(boxed.get("description")).isEqualTo(draft.get("description"));
    }

    private String loginImportEditor() throws Exception {
        jdbc.update("""
                INSERT INTO iam_account(id, username, display_name, password_hash)
                SELECT 8921, 'import-editor', '货架导入专员', password_hash FROM iam_account WHERE username='import-tester'
                """);
        jdbc.update("INSERT INTO iam_role(id, code, name) VALUES (8922, 'IMPORT_EDITOR', '仅编辑导入')");
        jdbc.update("""
                INSERT INTO iam_role_grant(role_id, permission_id, data_scope)
                SELECT 8922, id, 'ALL' FROM iam_permission
                WHERE code IN ('onSale','onSale.import','onSale.edit') AND deleted=0
                """);
        jdbc.update("INSERT INTO iam_account_role(account_id, role_id) VALUES (8921, 8922)");
        return response(200, send("POST", "/api/admin/v1/auth/login",
                Map.of("username", "import-editor", "password", PASSWORD), null, null)).get("accessToken").asString();
    }

    private static byte[] csv(String... rows) {
        String header = "商品名称,品类,售卖价格,成本价,单位,供应商名称,库存,累计销量,商品状态,发布状态";
        return (header + "\r\n" + String.join("\r\n", rows)).getBytes(StandardCharsets.UTF_8);
    }

    private JsonNode importCsv(String token, byte[] file, String mode, String strategy, String key) throws Exception {
        return response(200, upload(token, file, mode, strategy, key, "test.csv", "text/csv"));
    }

    private static byte[] legacyTemplate() throws Exception {
        try (var book = new XSSFWorkbook(); var output = new ByteArrayOutputStream()) {
            var header = book.createSheet("在售商品").createRow(0);
            var columns = List.of("SKU编码", "售卖单位", "箱规", "商品描述", "图片对象键", "货架状态", "当前版本");
            for (int i = 0; i < columns.size(); i++) {
                header.createCell(i).setCellValue(columns.get(i));
            }
            book.write(output);
            return output.toByteArray();
        }
    }

    private void seedCatalog() {
        jdbc.update("""
                INSERT INTO catalog_category (id, code, name, status, published)
                VALUES (801, 'IMPORT-CAT', '导入品类', 'ENABLED', 1)
                """);
        jdbc.update("""
                INSERT INTO catalog_spu (id, code, name, category_code, master_status)
                VALUES (811, 'IMPORT-SPU', '导入商品', 'IMPORT-CAT', 'ACTIVE')
                """);
        jdbc.update("""
                INSERT INTO catalog_sku (id, product_code, sku_code, spec_summary, base_price, pieces_per_box)
                VALUES (821, 'IMPORT-SPU', 'IMPORT-SKU-A', '规格 A', 10.00, 6),
                       (822, 'IMPORT-SPU', 'IMPORT-SKU-B', '规格 B', 11.00, 6),
                       (823, 'IMPORT-SPU', 'IMPORT-SKU-C', '规格 C', 12.00, 6)
                """);
    }

    private String number(String sku) {
        return jdbc.queryForObject("SELECT sale_product_no FROM catalog_listing WHERE sku_code = ? AND deleted = 0",
                String.class, sku);
    }

    private static byte[] fill(byte[] template, List<List<String>> entries) throws Exception {
        try (var book = new XSSFWorkbook(new ByteArrayInputStream(template));
                var output = new ByteArrayOutputStream()) {
            var sheet = book.getSheet("在售商品");
            assertThat(sheet.getRow(0).getCell(0).getStringCellValue()).isEqualTo("SKU编码");
            for (int index = 0; index < entries.size(); index++) {
                var row = sheet.createRow(index + 1);
                List<String> fields = entries.get(index);
                for (int column = 0; column < fields.size(); column++) {
                    row.createCell(column).setCellValue(fields.get(column));
                }
            }
            book.write(output);
            return output.toByteArray();
        }
    }

    private HttpResponse<String> upload(String token, byte[] file, String mode, String strategy, String key)
            throws Exception {
        return upload(token, file, mode, strategy, key, "test.xlsx", XLSX);
    }

    private HttpResponse<String> upload(String token, byte[] file, String mode, String strategy, String key,
                                        String filename, String type) throws Exception {
        String boundary = "MallListingImportBoundary";
        var parts = new ArrayList<byte[]>();
        parts.add(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + filename + "\""
                + "\r\nContent-Type: " + type + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        parts.add(file);
        parts.add(("\r\n--" + boundary + "\r\nContent-Disposition: form-data; name=\"importMode\""
                + "\r\n\r\n" + mode + "\r\n").getBytes(StandardCharsets.UTF_8));
        parts.add(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"duplicateStrategy\""
                + "\r\n\r\n" + strategy + "\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        HttpRequest request = request(LISTINGS + "/imports", token)
                .header("Idempotency-Key", key)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArrays(parts)).build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> send(String method, String path, Object body, String token, String key)
            throws Exception {
        var request = request(path, token);
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        if (body != null) {
            request.header("Content-Type", "application/json");
        }
        request.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest.Builder request(String path, String token) {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return request;
    }

    private JsonNode response(int status, HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        return json.readTree(response.body());
    }
}
