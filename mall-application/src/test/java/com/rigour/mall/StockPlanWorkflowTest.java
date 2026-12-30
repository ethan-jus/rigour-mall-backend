package com.rigour.mall;

import com.rigour.mall.web.admin.ExcelExport;
import java.io.ByteArrayInputStream;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;

@TestPropertySource(properties = {
        "mall.cos.public-bucket.enabled=true",
        "mall.cos.public-bucket.bucket=mall-test-1234567890",
        "mall.cos.public-bucket.region=ap-beijing",
        "mall.cos.public-bucket.secret-id=test-id",
        "mall.cos.public-bucket.secret-key=mock-secret",
        "mall.cos.public-bucket.key-prefix=catalog/listings",
        "mall.cos.public-bucket.delivery-base-url=https://media.example.test/public/"
})
class StockPlanWorkflowTest extends AdminHttpTestSupport {
    @Test
    void replacedCoverIsAvailableOnlyThroughVisibleHistoricalPlanItems() throws Exception {
        var admin = admin();
        var target = warehouse(admin, "图片快照仓");
        var sales = employee(admin, "cover-sales", target, "SALES");
        var inspector = employee(admin, "cover-inspect", target, "WAREHOUSE");
        var other = employee(admin, "cover-other", warehouse(admin, "图片隔离仓"), "WAREHOUSE");
        var support = employee(admin, "cover-support", target, "SUPPORT");
        String original = "catalog/listings/original.webp";
        String replacement = "catalog/listings/new.png";
        String preview = "supply/product-image?key=";
        String publicBase = "https://media.example.test/public/";
        jdbc.update("""
                INSERT INTO catalog_listing (id, sale_product_no, sku_code, product_code,
                        display_title, description, sale_price, sale_unit_mode, box_qty, channel_code, status)
                VALUES (8120, 'ZS8120', 'CHECK-A', 'CHECK-GOODS',
                        '验证主图', '', 10, 'CASE', 6, 'MINI_PROGRAM', 'ON_SALE'),
                       (8122, 'ZS8122', 'CHECK-A', 'CHECK-GOODS',
                        '其他渠道', '', 10, 'SINGLE', 1, 'OTHER', 'ON_SALE')
                """);
        try {
            jdbc.update("""
                    INSERT INTO catalog_listing_image (id, sale_product_no, file_ref, is_cover)
                    VALUES (8121, 'ZS8120', JSON_OBJECT('file_key', ?, 'url', ''), 1)
                    """, original);
            var skus = sales.read("supply/skus?keyword=CHECK-A");
            assertThat(skus.get("total").asInt()).isOne();
            assertThat(skus.at("/items/0/imageKey").asString()).isEqualTo(original);
            assertThat(skus.at("/items/0/salePrice").asInt()).isEqualTo(60);
            assertThat(skus.at("/items/0/saleUnitMode").asString()).isEqualTo("CASE");
            assertThat(skus.at("/items/0/saleUnitQty").asInt()).isEqualTo(6);
            assertThat(skus.at("/items/0/packQty").asInt()).isEqualTo(12);
            var plan = create(sales, plan(target.get("id").asString(), box(1)));
            jdbc.update("UPDATE catalog_listing_image SET deleted = 1 WHERE id = 8121");
            jdbc.update("""
                    INSERT INTO catalog_listing_image (id, sale_product_no, file_ref, is_cover)
                    VALUES (8123, 'ZS8120', JSON_OBJECT('file_key', ?, 'url', ''), 1)
                    """, replacement);
            assertThat(sales.read("supply/skus?keyword=CHECK-A").at("/items/0/imageKey").asString()).isEqualTo(replacement);
            assertThat(sales.read(plan).at("/items/0/imageKey").asString()).isEqualTo(original);
            String image = preview + original;
            var response = sales.get(image);
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.headers().firstValue("Cache-Control")).contains("private, no-store");
            assertThat(json.readTree(response.body())).isEqualTo(json.valueToTree(Map.of("url", publicBase + original)));
            assertThat(sales.get(preview).statusCode()).isEqualTo(404);
            assertThat(sales.get(preview + "catalog/listings/" + "a".repeat(512)).statusCode()).isEqualTo(404);
            assertThat(sales.get(preview + "catalog/listings/Original.webp").statusCode()).isEqualTo(404);
            assertThat(inspector.get(image).statusCode()).isEqualTo(404);
            admin.write("POST", plan + "/reviews", decision(1, "APPROVED", ""), 201);
            assertThat(inspector.read(plan.replace("stock-plans", "arrivals")).at("/items/0/imageKey").asString())
                    .isEqualTo(original);
            assertThat(inspector.read(image).get("url").asString()).isEqualTo(publicBase + original);
            assertThat(other.get(image).statusCode()).isEqualTo(404);
            String current = preview + replacement;
            assertThat(new Browser().get(current).statusCode()).isEqualTo(401);
            assertThat(support.get(current).statusCode()).isEqualTo(403);
            assertThat(other.read(current).get("url").asString()).isEqualTo(publicBase + replacement);
            jdbc.update("UPDATE catalog_spu SET enabled = 0 WHERE id = 8110");
            assertThat(other.get(current).statusCode()).isEqualTo(404);
            assertThat(sales.read(image).get("url").asString()).isEqualTo(publicBase + original);
            jdbc.update("UPDATE catalog_spu SET enabled = 1 WHERE id = 8110");
            for (String invalid : List.of("legacy.jpg", "mall/private/file.png", "catalog/listings/../file.png")) {
                jdbc.update("UPDATE catalog_listing_image SET file_ref = JSON_OBJECT('file_key', ?, 'url', '') WHERE id = 8123", invalid);
                assertThat(other.get(preview + invalid).statusCode()).isEqualTo(404);
            }
            jdbc.update("UPDATE catalog_listing_image SET file_ref = JSON_OBJECT('file_key','catalog/listings/球.jpg','url','') WHERE id = 8123");
            String encoded = "catalog/listings/%E7%90%83.jpg";
            assertThat(other.read(preview + encoded).get("url").asString()).isEqualTo(publicBase + encoded);
            jdbc.update("UPDATE catalog_listing SET sale_unit_mode = 'SINGLE', box_qty = 12 WHERE id = 8120");
            var single = sales.read("supply/skus?keyword=CHECK-A");
            assertThat(single.at("/items/0/salePrice").asInt()).isEqualTo(10);
            assertThat(single.at("/items/0/saleUnitQty").asInt()).isOne();
            assertThat(single.at("/items/0/packQty").asInt()).isEqualTo(12);
            jdbc.update("UPDATE catalog_listing SET status = 'OFF_SHELF' WHERE id = 8120");
            assertThat(other.get(preview + encoded).statusCode()).isEqualTo(404);
            var offShelf = sales.read("supply/skus?keyword=CHECK-A");
            assertThat(offShelf.get("total").asInt()).isOne();
            assertThat(offShelf.at("/items/0/salePrice").isNull()).isTrue();
            assertThat(offShelf.at("/items/0/saleUnitQty").isNull()).isTrue();
            assertThat(offShelf.at("/items/0/imageKey").isNull()).isTrue();
        } finally {
            jdbc.update("UPDATE catalog_spu SET enabled = 1 WHERE id = 8110");
            jdbc.update("DELETE FROM catalog_listing_image WHERE id IN (8121, 8123) AND sale_product_no = 'ZS8120'");
            jdbc.update("DELETE FROM catalog_listing WHERE id IN (8120, 8122) AND sku_code = 'CHECK-A'");
        }
    }

    @Test
    void openApiSeparatesPlanAndWarehouseSummariesAndReceiptContracts() throws Exception {
        var request = HttpRequest.newBuilder(uri("").resolve("/v3/api-docs")).GET().build();
        var result = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(result.statusCode()).isEqualTo(200);
        var report = json.readTree(result.body());
        var schemas = report.path("components").path("schemas");
        var ledger = report.path("paths").path("/api/admin/v1/supply/warehouses/{id}/ledger/export").path("get");
        assertThat(ledger.path("parameters").toString()).contains("keyword", "lotId", "transitOnly", "supplier");
        assertThat(ledger.at("/responses/200/content").propertyNames()).containsExactly("text/csv");
        var image = report.path("paths").path("/api/admin/v1/supply/product-image").at("/get/responses/200/content");
        assertThat(image.propertyNames()).containsExactly("application/json");
        var link = image.path("application/json").at("/schema/$ref").asString();
        assertThat(report.at(link.substring(1)).path("properties").propertyNames()).containsExactly("url");
        var detail = schemas.path("Detail").path("properties");
        var plan = detail.path("plan").path("$ref").asString();
        var receipt = detail.path("receipts").path("items").path("$ref").asString();
        assertThat(report.at(plan.substring(1)).path("properties").propertyNames()).contains("planNo", "revision");
        assertThat(report.at(receipt.substring(1)).path("properties").propertyNames())
                .contains("receiptNo", "inspectorId");
        var receive = report.path("paths").path("/api/admin/v1/arrivals/{id}/deliveries/{deliveryId}/receipts");
        var body = receive.at("/post/requestBody/content/application~1json/schema/$ref").asString();
        assertThat(report.at(body.substring(1)).path("properties").propertyNames()).contains("requestKey", "version");
    }

    @Test
    void reassignedWarehouseNeverExposesRejectedRevisionToTheNewReviewer() throws Exception {
        var admin = admin();
        var before = warehouse(admin, "重提前仓");
        var after = warehouse(admin, "重提后仓");
        admin.write("POST", "system/roles", Map.of("code", "REVISION_REVIEW", "name", "分仓审核",
                "enabled", true, "grants", List.of(grant("stockPlans", "UNIT"),
                        grant("stockPlans.review", "UNIT"))), 201);
        var first = employee(admin, "first-reviewer", before, "REVISION_REVIEW");
        var next = employee(admin, "next-reviewer", after, "REVISION_REVIEW");
        var request = plan(before.get("id").asString(), box(1));
        String path = create(admin, request);
        String image = "catalog/listings/rejected.webp";
        String preview = "supply/product-image?key=" + image;
        jdbc.update("UPDATE supply_stock_plan_item SET image_key = ? WHERE plan_id = ?",
                image, admin.read(path).at("/plan/id").asLong());
        assertThat(next.get(path).statusCode()).isEqualTo(404);
        first.write("POST", path + "/reviews", decision(1, "REJECTED", "原仓审批意见"), 201);
        request.remove("requestKey");
        request.put("warehouseId", after.get("id").asString());
        request.put("version", 2);
        admin.write("PUT", path, request, 204);
        assertThat(first.get(path).statusCode()).isEqualTo(404);
        assertThat(next.read(path).get("reviews").size()).isZero();
        next.write("POST", path + "/reviews", decision(3, "APPROVED", ""), 201);
        var current = next.read(path);
        assertThat(current.get("reviews").size()).isOne();
        assertThat(current.toString()).doesNotContain("重提前仓", "原仓审批意见");
        assertThat(admin.read(path).get("reviews").size()).isEqualTo(2);
        assertThat(admin.read(preview).get("url").asString()).isEqualTo("https://media.example.test/public/" + image);
        assertThat(admin.get(preview.replace("rejected", "Rejected")).statusCode()).isEqualTo(404);
        assertThat(first.get(preview).statusCode()).isEqualTo(404);
        assertThat(next.get(preview).statusCode()).isEqualTo(404);
        var inspector = employee(admin, "new-inspector", after, "WAREHOUSE");
        assertThat(inspector.get(preview).statusCode()).isEqualTo(404);
    }

    @Test
    void draftRejectionAndResubmissionKeepBothSnapshotsAndRaceSafeReviews() throws Exception {
        var admin = admin();
        var target = warehouse(admin, "备货快照仓");
        var sales = employee(admin, "plan-sales", target, "SALES");
        var id = target.get("id").asString();
        var box = box(1);
        var form = plan(id, box);
        form.put("submit", false);
        String removed = create(sales, form);
        sales.write("DELETE", removed + "?version=1", null, 204);
        assertThat(sales.get(removed).statusCode()).isEqualTo(404);
        form.put("requestKey", key());
        String path = create(sales, form);
        sales.write("POST", "stock-plans", form, 409);
        var draft = sales.read(path).get("plan");
        assertThat(draft.get("submittedAt").isNull()).isTrue();
        assertThat(draft.get("actions").toString()).contains("stockPlans.submit");
        assertThat(admin.get(path).statusCode()).isEqualTo(404);
        form.remove("requestKey");
        form.put("submit", true);
        form.put("version", 1);
        Instant started = Instant.now().minusSeconds(5);
        sales.write("PUT", path, form, 204);
        Instant submittedAt = Instant.parse(sales.read(path).get("plan").get("submittedAt").asString());
        assertThat(submittedAt).isBetween(started, Instant.now().plusSeconds(5));
        sales.write("PUT", path, form, 409);
        sales.write("DELETE", path + "?version=2", null, 409);
        assertThat(sales.get(path + "/export").statusCode()).isEqualTo(403);
        admin.write("POST", path + "/reviews", decision(2, "REJECTED", " "), 400);
        admin.write("POST", path + "/reviews", decision(2, "REJECTED", "调整预测"), 201);
        form.put("version", 3);
        form.put("items", List.of(box(2)));
        sales.write("PUT", path, form, 204);
        race(admin, path + "/reviews", decision(4, "APPROVED", "同意"), decision(4, "APPROVED", "确认"));
        var current = admin.read(path);
        assertThat(current.get("reviews").size()).isEqualTo(2);
        var previous = json.readTree(current.get("reviews").get(0).get("snapshotJson").asString());
        assertThat(previous.get("items").get(0).get("requestedQty").asInt()).isEqualTo(12);
        assertThat(current.get("plan").get("revision").asInt()).isEqualTo(2);
        assertThat(current.get("items").get(0).get("requestedQty").asInt()).isEqualTo(24);
        assertThat(current.get("plan").get("status").asString()).isEqualTo("APPROVED");
        try {
            jdbc.update("UPDATE catalog_sku SET pieces_per_box = 10 WHERE id = 8101");
            jdbc.update("UPDATE catalog_spu SET name = '更新后商品' WHERE id = 8110");
            jdbc.update("UPDATE supply_warehouse SET detail_address = '更新后地址' WHERE id = ?", Long.valueOf(id));
            var frozen = sales.read(path).get("items").get(0);
            assertThat(frozen.get("productName").asString()).isEqualTo("验证商品");
            assertThat(frozen.get("packQty").asInt()).isEqualTo(12);
            assertThat(frozen.get("inputQty").asInt()).isEqualTo(2);
            assertThat(frozen.get("approvedQty").asInt()).isEqualTo(24);
            var export = admin.get(path + "/export");
            assertThat(export.statusCode()).as(export.body()).isEqualTo(200);
            assertThat(export.body()).contains("验证商品", "本单地址", "2027-03-17", "\"箱\",\"2\",\"12\",\"24\"")
                    .doesNotContain("更新后", "供应商", "采购价");
        } finally {
            jdbc.update("UPDATE catalog_sku SET pieces_per_box = 12 WHERE id = 8101");
            jdbc.update("UPDATE catalog_spu SET name = '验证商品' WHERE id = 8110");
        }
    }

    @Test
    void exportsRequireSeparatePermissionsAndRespectRowFiltersAndWarehouseScope() throws Exception {
        var admin = admin();
        var primary = warehouse(admin, "导出主仓");
        var branch = warehouse(admin, "导出分仓");
        admin.write("POST", "system/roles", Map.of("code", "PLAN_EXPORT", "name", "查看全部只导出分仓",
                "enabled", true, "grants", List.of(grant("stockPlans", "ALL"), grant("stockPlans.review", "ALL"),
                        grant("stockPlans.reviewExport", "UNIT"), grant("stockPlans.purchase", "ALL"),
                        grant("stockPlans.export", "UNIT"), grant("stockPlans.listExport", "UNIT"),
                        grant("arrivals", "ALL"), grant("arrivals.export", "UNIT"))), 201);
        var reviewer = employee(admin, "plan-export", branch, "PLAN_EXPORT");
        var form = plan(primary.get("id").asString(), box(2));
        form.put("items", List.of(box(2), Map.of("skuId", "8102", "unitMode", "PIECE", "inputQty", 17,
                "expectedOn", "2027-03-21", "receivingWarehouseId", branch.get("id").asString())));
        String path = create(admin, form);
        var relocated = new HashMap<>(warehouseForm("导出分仓"));
        relocated.put("version", branch.get("version").asLong());
        relocated.put("cityCode", "410100");
        relocated.put("districtCode", "410102");
        admin.write("PUT", "supply/warehouses/" + branch.get("id").asString(), relocated, 204);
        var pending = reviewer.read(path);
        var first = pending.get("items").get(0);
        var second = pending.get("items").get(1);
        assertThat(first.get("receivingAddress").asString()).isEqualTo("本单地址");
        assertThat(second.get("receivingAddress").asString()).isEqualTo("河南省洛阳市洛龙区验证路1号");
        assertThat(first.get("actions").toString()).doesNotContain("stockPlans.reviewExport");
        assertThat(second.get("actions").toString()).contains("stockPlans.reviewExport");
        assertThat(pending.get("plan").get("actions").toString()).contains("stockPlans.reviewExport");
        assertThat(reviewer.read("stock-plans?warehouseId=" + primary.get("id").asString())
                .at("/items/0/actions").toString()).contains("\"stockPlans.review\"");
        assertThat(excel(reviewer, path + "/review-export"))
                .contains("申请件数", "CHECK-B", "导出分仓").doesNotContain("CHECK-A", "本单地址");
        assertThat(reviewer.download(path + "/review-export?itemId=" + first.get("id").asString()).statusCode())
                .isEqualTo(404);
        assertThat(reviewer.download(path + "/export?format=xlsx").statusCode()).isEqualTo(404);
        reviewer.write("POST", path + "/reviews", decision(1, "APPROVED", ""), 201);
        assertThat(reviewer.download(path + "/review-export").statusCode()).isEqualTo(404);
        assertThat(excel(reviewer, path + "/export?format=xlsx&itemId=" + second.get("id").asString()))
                .contains("批准件数", "CHECK-B", "导出分仓", "河南省洛阳市洛龙区验证路1号")
                .doesNotContain("CHECK-A", "本单地址", "郑州市", "中原区");
        String category = java.net.URLEncoder.encode("验证品类", java.nio.charset.StandardCharsets.UTF_8);
        assertThat(excel(admin, path + "/export?format=xlsx&categoryName=" + category))
                .contains("CHECK-A", "CHECK-B", "本单地址");
        admin.write("POST", path + "/deliveries", shipment(2, second.get("id").asString(), 7), 201);
        String number = pending.get("plan").get("planNo").asString();
        String filter = "?keyword=" + number + "&warehouseId=" + branch.get("id").asString();
        String other = "?keyword=" + number + "&warehouseId=" + primary.get("id").asString();
        for (String endpoint : List.of("stock-plans", "arrivals")) {
            var row = admin.read(endpoint + filter).at("/items/0");
            assertThat(row.get("receivingWarehouseName").asString()).isEqualTo("导出分仓");
            assertThat(row.get("receivingAddress").asString()).isEqualTo(second.get("receivingAddress").asString());
            assertThat(row.get("productName").asString()).isEqualTo(second.get("productName").asString());
            assertThat(row.get("warehouseCount").asInt()).isEqualTo(2);
            assertThat(row.get("approvedQty").asInt()).isEqualTo(41);
            var summary = admin.read(endpoint + "/summary" + filter);
            assertThat(summary.get("approvedQty").asInt()).isEqualTo(41);
            assertThat(summary.get("awaitingCount").asInt()).isOne();
            assertThat(admin.read(endpoint + "/summary" + other).get("awaitingCount").asInt()).isZero();
            assertThat(admin.read(endpoint + other + "&pendingOnly=true").get("total").asInt()).isZero();
            assertThat(admin.read(endpoint + other + "&shippedFrom=2026-12-10").get("total").asInt()).isZero();
            assertThat(excel(admin, endpoint + "/export" + filter)).contains("导出分仓").doesNotContain("导出主仓");
        }
        for (String endpoint : List.of("stock-plans/export", "arrivals/export")) {
            assertThat(excel(reviewer, endpoint + "?keyword=" + number + "&planMonth=2027-03"))
                    .contains(number, "导出分仓", "待验收").doesNotContain("导出主仓", "本单地址");
            assertThat(excel(reviewer, endpoint + "?keyword=CHECK-A")).doesNotContain(number);
            assertThat(excel(reviewer, endpoint + "?planMonth=2027-04")).doesNotContain(number);
        }

        // 主仓 24 件已全部验收，分仓 7 件待验、10 件可发。筛主仓仍展示授权整单汇总。
        admin.write("POST", path + "/deliveries", shipment(3, first.get("id").asString(), 24), 201);
        String arrival = path.replace("stock-plans", "arrivals");
        var line = admin.read(arrival).at("/deliveryItems/1");
        admin.write("POST", receiptPath(arrival, line), receipt(4, line, 24, 0, ""), 201);
        for (String endpoint : List.of("stock-plans", "arrivals")) {
            var done = admin.read(endpoint + other).at("/items/0");
            assertThat(done.get("approvedQty").asInt()).isEqualTo(41);
            assertThat(done.get("pendingQty").asInt()).isEqualTo(7);
            assertThat(done.get("remainingQty").asInt()).isEqualTo(10);
            assertThat(done.get("progress").asString()).isEqualTo("PARTIAL");
            assertThat(done.get("actions").toString()).contains("stockPlans.purchase", "\"arrivals\"")
                    .doesNotContain("arrivals.ship", "arrivals.receive");
            for (String query : List.of(filter, "?keyword=" + number)) {
                assertThat(admin.read(endpoint + query).at("/items/0/actions").toString())
                        .contains("arrivals.ship", "arrivals.receive");
            }
        }
    }

    @Test
    void listExportReturnsEveryMatchingPlanOnceAcrossBatchBoundary() throws Exception {
        var admin = admin();
        var warehouseId = warehouse(admin, "跨页导出仓").get("id").asLong();
        jdbc.update("""
                INSERT INTO supply_stock_plan (id, plan_no, warehouse_id, plan_month, status, applicant_id)
                WITH RECURSIVE seq(n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < 201)
                SELECT 95000 + n, CONCAT('EXPORT-BATCH-', n), ?, '2027-03', 'APPROVED', 8500 FROM seq
                """, warehouseId);
        try {
            jdbc.update("""
                    INSERT INTO supply_stock_plan_item (id, plan_id, sku_id, requested_qty, approved_qty,
                        receiving_warehouse_id, receiving_warehouse_name, product_name, category_name, expected_on)
                    SELECT id, id, 8101, 1, 1, warehouse_id, '跨页导出仓', '验证商品', '验证品类', '2027-03-10'
                    FROM supply_stock_plan WHERE warehouse_id = ? AND plan_no LIKE 'EXPORT-BATCH-%'
                    """, warehouseId);
            var workbook = excel(admin, "stock-plans/export?keyword=EXPORT-BATCH-&page=2&size=1");
            var numbers = workbook.lines().filter(value -> value.startsWith("EXPORT-BATCH-")).toList();
            assertThat(numbers).containsExactlyElementsOf(
                    IntStream.rangeClosed(1, 201).mapToObj(i -> "EXPORT-BATCH-" + (202 - i)).toList());
        } finally {
            jdbc.update("""
                    DELETE FROM supply_stock_plan_item
                    WHERE receiving_warehouse_id = ? AND id BETWEEN 95001 AND 95201
                    """, warehouseId);
            jdbc.update("DELETE FROM supply_stock_plan WHERE warehouse_id = ? AND plan_no LIKE 'EXPORT-BATCH-%'",
                    warehouseId);
        }
    }

    private static String excel(Browser browser, String path) throws Exception {
        var download = browser.download(path);
        assertThat(download.statusCode()).as(path).isEqualTo(200);
        assertThat(download.headers().firstValue("Content-Type")).hasValue(ExcelExport.MIME);
        try (var workbook = WorkbookFactory.create(new ByteArrayInputStream(download.body()))) {
            var values = new StringBuilder();
            for (var row : workbook.getSheetAt(0)) {
                row.forEach(cell -> values.append(cell.getStringCellValue()).append('\n'));
            }
            return values.toString();
        }
    }

    @Test
    void scopedBuyerAndInspectorCanOnlyActOnTheirReceivingWarehouse() throws Exception {
        var admin = admin();
        var north = warehouse(admin, "分仓北");
        var south = warehouse(admin, "分仓南");
        admin.write("POST", "system/roles", Map.of("code", "PLAN_APPROVER", "name", "计划审核",
                "enabled", true, "grants", List.of(grant("stockPlans", "ALL"), grant("stockPlans.review", "ALL"))), 201);
        admin.write("POST", "system/roles", Map.of("code", "PLAN_BUYER", "name", "计划采购",
                "enabled", true, "grants", List.of(grant("stockPlans", "UNIT"), grant("stockPlans.purchase", "UNIT"),
                        grant("stockPlans.export", "UNIT"), grant("arrivals", "UNIT"), grant("arrivals.ship", "UNIT"))), 201);
        var reviewer = employee(admin, "plan-review", north, "PLAN_APPROVER");
        var buyer = employee(admin, "plan-buyer", south, "PLAN_BUYER");
        var inspector = employee(admin, "south-inspect", south, "WAREHOUSE");
        var other = employee(admin, "north-inspect", north, "WAREHOUSE");
        var sales = employee(admin, "north-sales", north, "SALES");
        var southItem = Map.of("skuId", "8102", "unitMode", "PIECE", "inputQty", 7, "expectedOn", "2027-03-21",
                "receivingWarehouseId", south.get("id").asString());
        var form = plan(north.get("id").asString(), box(1));
        form.put("items", List.of(box(1), southItem));
        sales.write("POST", "stock-plans", form, 404);
        String path = create(admin, form);
        String arrival = path.replace("stock-plans", "arrivals");
        assertThat(buyer.get(path).statusCode()).isEqualTo(404);
        assertThat(inspector.get(arrival).statusCode()).isEqualTo(404);
        admin.write("POST", path + "/reviews", decision(1, "APPROVED", ""), 403);
        buyer.write("POST", path + "/reviews", decision(1, "APPROVED", ""), 403);
        assertThat(reviewer.download(path + "/review-export").statusCode()).isEqualTo(403);
        assertThat(buyer.download("stock-plans/export").statusCode()).isEqualTo(403);
        assertThat(inspector.download("arrivals/export").statusCode()).isEqualTo(403);
        assertThat(reviewer.get("arrivals/batches").statusCode()).isEqualTo(403);
        reviewer.write("POST", path + "/reviews", decision(1, "APPROVED", ""), 201);
        var lines = admin.read(path).get("items");
        String first = lines.get(0).get("id").asString();
        String second = lines.get(1).get("id").asString();
        // 停用表头仓不应扩大实际收货仓的权限，也不应妨碍实际收货仓办理自己的行。
        jdbc.update("UPDATE supply_warehouse SET status = 'DISABLED' WHERE id = ?", north.get("id").asLong());
        assertThat(admin.read(path).get("items").get(0).get("actions").toString()).doesNotContain("arrivals.ship");
        var scoped = buyer.read(path);
        assertThat(scoped.get("plan").get("deliveryAddress").isNull()).isTrue();
        assertThat(scoped.get("items").size()).isEqualTo(1);
        assertThat(scoped.get("items").get(0).get("id").asString()).isEqualTo(second);
        assertThat(scoped.get("plan").get("approvedQty").asInt()).isEqualTo(7);
        assertThat(scoped.get("plan").get("categoryName").asString()).isEqualTo("验证品类");
        assertThat(scoped.get("plan").get("warehouseCount").asInt()).isOne();
        assertThat(scoped.get("plan").get("actions").toString()).contains("arrivals");
        assertThat(buyer.read(arrival).get("plan").get("actions").toString()).contains("stockPlans.purchase");
        assertThat(scoped.get("reviews").size()).isZero();
        assertThat(buyer.read("stock-plans?keyword=CHECK-A").get("total").asLong()).isZero();
        assertThat(buyer.read("stock-plans?keyword=CHECK-B&planMonth=2027-03").get("total").asLong()).isOne();
        assertThat(buyer.read("stock-plans/summary?keyword=CHECK-A").get("approvedQty").asLong()).isZero();
        assertThat(buyer.get(path + "/export").body()).contains("CHECK-B", "分仓南").doesNotContain("CHECK-A", "本单地址");
        assertThat(buyer.get(path + "/export?itemId=" + first).statusCode()).isEqualTo(404);
        buyer.write("POST", path + "/deliveries", shipment(2, first, 1), 404);
        buyer.write("POST", path + "/deliveries", shipment(2, second, 7), 201);
        var data = inspector.read(arrival);
        assertThat(data.get("deliveries").get(0).get("createdByName").asString()).isEqualTo("plan-buyer");
        String tracking = data.get("plan").get("trackingNo").asString();
        assertThat(tracking).startsWith("TRACK-");
        assertThat(data.get("plan").get("carrierName").asString()).isEqualTo("验证物流");
        assertThat(other.read("arrivals?keyword=" + tracking).get("total").asInt()).isZero();
        assertThat(inspector.read("arrivals?keyword=" + tracking).get("total").asInt()).isOne();
        var line = data.get("deliveryItems").get(0);
        String receive = receiptPath(arrival, line);
        var receipt = receipt(3, line, 7, 0, "");
        buyer.write("POST", receive, receipt, 403);
        other.write("POST", receive, receipt, 404);
        inspector.write("POST", receive, receipt, 201);
        var received = inspector.read(arrival);
        assertThat(received.get("plan").get("progress").asString()).isEqualTo("COMPLETED");
        assertThat(received.get("receipts").get(0).get("inspectorName").asString()).isEqualTo("south-inspect");
        assertThat(received.get("plan").get("inspectedAt").asString())
                .isEqualTo(received.get("receipts").get(0).get("inspectedAt").asString());
        assertThat(other.read(arrival).get("plan").get("inspectedAt").isNull()).isTrue();
        assertThat(admin.read(arrival).get("plan").get("progress").asString()).isEqualTo("PARTIAL");
        var totals = inspector.read("arrivals/summary");
        assertThat(totals.get("approvedQty").asInt()).isEqualTo(7);
        assertThat(totals.get("qualifiedQty").asInt()).isEqualTo(7);
        assertThat(totals.get("completedCount").asInt()).isOne();
        assertThat(other.read(arrival).get("deliveryItems").size()).isZero();
    }

    @Test
    void arrivalBatchesLocateTheRightWaybillAndCountEachShipmentLineOnlyOnce() throws Exception {
        var admin = admin();
        var warehouse = warehouse(admin, "按运单验收仓");
        var sales = employee(admin, "batch-sales", warehouse, "SALES");
        var inspector = employee(admin, "batch-staff", warehouse, "WAREHOUSE");
        var outsider = employee(admin, "batch-other", warehouse(admin, "运单隔离仓"), "WAREHOUSE");
        String list = "arrivals/batches";
        assertThat(new Browser().get(list).statusCode()).isEqualTo(401);
        assertThat(outsider.read(list).get("total").asInt()).isZero();
        for (String filter : List.of("state=SHIPPED", "warehouseId=0", "page=0", "size=101",
                "keyword=" + "x".repeat(129))) {
            assertThat(inspector.get(list + "?" + filter).statusCode()).as(filter).isEqualTo(400);
        }

        String warehouseId = warehouse.get("id").asString();
        var form = plan(warehouseId, box(1));
        form.put("items", List.of(box(1), Map.of("skuId", "8102", "unitMode", "PIECE",
                "inputQty", 2, "expectedOn", "2027-03-21")));
        String path = create(sales, form);
        admin.write("POST", path + "/reviews", decision(1, "APPROVED", ""), 201);
        var plan = admin.read(path);
        String first = plan.at("/items/0/id").asString();
        String second = plan.at("/items/1/id").asString();
        var original = shipment(2, first, 4);
        original.put("items", List.of(Map.of("planItemId", first, "shippedQty", 4),
                Map.of("planItemId", second, "shippedQty", 2)));
        admin.write("POST", path + "/deliveries", original, 201);
        admin.write("POST", path + "/deliveries", shipment(3, first, 8), 201);
        String arrival = path.replace("stock-plans", "arrivals");
        var lines = inspector.read(arrival).get("deliveryItems");
        var older = lines.get(0);
        var newer = lines.get(2);
        String scoped = list + "?warehouseId=" + warehouseId;
        assertThat(inspector.read(scoped + "&size=1").at("/items/0/deliveryId")).isEqualTo(newer.get("deliveryId"));
        inspector.write("POST", receiptPath(arrival, older), receipt(4, older, 1, 1, "破损"), 201);
        inspector.write("POST", receiptPath(arrival, older), receipt(5, older, 2, 0, ""), 201);
        inspector.write("POST", receiptPath(arrival, newer), receipt(6, newer, 0, 8, "全部拒收"), 201);

        var page = inspector.read(scoped + "&size=1&keyword=" + plan.at("/plan/planNo").asString());
        assertThat(page.get("total").asInt()).isEqualTo(2);
        assertThat(page.get("items").size()).isOne();
        var batch = page.at("/items/0");
        assertThat(batch.get("planId")).isEqualTo(plan.at("/plan/id"));
        assertThat(batch.get("deliveryId")).isEqualTo(older.get("deliveryId"));
        assertThat(batch.get("trackingNo").asString()).isEqualTo(original.get("trackingNo"));
        assertThat(batch.get("receivingWarehouseId").asString()).isEqualTo(warehouseId);
        assertThat(batch.get("itemCount").asInt()).isEqualTo(2);
        assertThat(batch.get("shippedQty").asInt()).isEqualTo(6);
        assertThat(batch.get("qualifiedQty").asInt()).isEqualTo(3);
        assertThat(batch.get("rejectedQty").asInt()).isOne();
        assertThat(batch.get("pendingQty").asInt()).isEqualTo(2);
        for (String keyword : List.of(original.get("trackingNo").toString(),
                batch.get("deliveryNo").asString(), "CHECK-B")) {
            var match = inspector.read(scoped + "&keyword=" + keyword);
            assertThat(match.get("total").asInt()).isOne();
            assertThat(match.at("/items/0/shippedQty").asInt()).isEqualTo(6);
            assertThat(outsider.read(scoped + "&keyword=" + keyword).get("total").asInt()).isZero();
        }
        assertThat(inspector.read(scoped + "&state=PENDING").get("total").asInt()).isOne();
        var done = inspector.read(scoped + "&state=COMPLETED");
        assertThat(done.get("total").asInt()).isOne();
        assertThat(done.at("/items/0/rejectedQty").asInt()).isEqualTo(8);
        assertThat(inspector.read(scoped + "&size=1&page=2").at("/items/0")).isEqualTo(done.at("/items/0"));
    }

    @Test
    void partialRejectionReducesPurchaseTransitBeforeDeliveryCloses() throws Exception {
        var admin = admin();
        var local = warehouse(admin, "部分拒收追溯仓");
        var sales = employee(admin, "partial-sales", local, "SALES");
        String id = local.get("id").asString();
        String path = create(sales, plan(id, box(1)));
        String arrival = path.replace("stock-plans", "arrivals");
        admin.write("POST", path + "/reviews", decision(1, "APPROVED", ""), 201);
        String item = admin.read(path).at("/items/0/id").asString();
        admin.write("POST", path + "/deliveries", shipment(2, item, 4), 201);
        var line = admin.read(arrival).at("/deliveryItems/0");
        String receive = receiptPath(arrival, line);
        String inventory = "supply/warehouses/" + id + "/inventory";
        admin.write("POST", receive, receipt(3, line, 1, 1, "破损"), 201);
        var partial = admin.read(inventory);
        assertThat(partial.at("/purchaseTransit/0/inspectedQty").asInt()).isEqualTo(2);
        assertThat(partial.at("/balances/0/inTransitQty").asInt()).isEqualTo(2);
        admin.write("POST", receive, receipt(4, line, 2, 0, ""), 201);
        assertThat(admin.read(inventory).get("purchaseTransit").size()).isZero();
        inventory(id, 3, 0);
    }

    @Test
    void purchaseLedgerLinksInTransitAndFullyRejectedGoodsWithoutLots() throws Exception {
        var admin = admin();
        var local = warehouse(admin, "在途追溯仓");
        var other = warehouse(admin, "异仓追溯隔离");
        var sales = employee(admin, "ledger-sales", local, "SALES");
        String id = local.get("id").asString();
        String path = create(sales, plan(id, box(1)));
        String arrival = path.replace("stock-plans", "arrivals");
        admin.write("POST", path + "/reviews", decision(1, "APPROVED", ""), 201);
        var plan = admin.read(path);
        String number = plan.at("/plan/planNo").asString();
        admin.write("POST", path + "/deliveries", shipment(2, plan.at("/items/0/id").asString(), 4), 201);
        String inventory = "supply/warehouses/" + id + "/inventory";
        var transit = admin.read(inventory);
        assertThat(transit.get("lots").size()).isZero();
        assertThat(transit.at("/purchaseTransit/0/planNo").asString()).isEqualTo(number);
        assertThat(transit.at("/purchaseTransit/0/shippedQty").asInt()).isEqualTo(4);
        assertThat(transit.at("/purchaseTransit/0/inspectedQty").asInt()).isZero();
        assertThat(admin.read("supply/warehouses/" + other.get("id").asString() + "/inventory")
                .get("purchaseTransit").size()).isZero();
        assertThat(transit.at("/ledger/0/bizType").asString()).isEqualTo("PURCHASE_SHIP");
        assertThat(transit.at("/ledger/0/sourcePlanNo").asString()).isEqualTo(number);

        var line = admin.read(arrival).at("/deliveryItems/0");
        admin.write("POST", receiptPath(arrival, line), receipt(3, line, 0, 4, "全部拒收"), 201);
        var rejected = admin.read(inventory);
        assertThat(rejected.get("lots").size()).isZero();
        assertThat(rejected.get("purchaseTransit").size()).isZero();
        assertThat(rejected.get("ledger").size()).isEqualTo(2);
        assertThat(rejected.at("/ledger/0/bizType").asString()).isEqualTo("PURCHASE_IN");
        assertThat(rejected.at("/ledger/0/sourcePlanNo").asString()).isEqualTo(number);

        var inspectedAt = admin.read(arrival).at("/plan/inspectedAt").asString();
        var day = Instant.parse(inspectedAt).atZone(ZoneId.of("Asia/Shanghai")).toLocalDate();
        String query = "?warehouseId=" + id + "&keyword=" + number;
        String byDay = query + "&inspectedFrom=" + day + "&inspectedTo=" + day;
        assertThat(admin.read("arrivals" + byDay).at("/items/0/inspectedAt").asString()).isEqualTo(inspectedAt);
        jdbc.update("UPDATE supply_purchase_receipt SET warehouse_id = ? WHERE delivery_id = ?",
                other.get("id").asLong(), line.get("deliveryId").asLong());
        var mismatch = admin.read(inventory);
        assertThat(mismatch.at("/ledger/0/sourcePlanNo").isNull()).isTrue();
        assertThat(mismatch.at("/ledger/1/sourcePlanNo").asString()).isEqualTo(number);
        for (String endpoint : List.of("stock-plans", "arrivals")) {
            assertThat(admin.read(endpoint + byDay).get("total").asInt()).isZero();
            assertThat(admin.read(endpoint + query).at("/items/0/inspectedAt").isNull()).isTrue();
        }
        assertThat(admin.read(arrival).at("/plan/inspectedAt").isNull()).isTrue();
    }

    @Test
    void mixedWarehouseDeliveryCannotBeClosedOrPostedToTheFirstWarehouse() throws Exception {
        var admin = admin();
        var a = warehouse(admin, "旧批次甲仓");
        var b = warehouse(admin, "旧批次乙仓");
        var sales = employee(admin, "legacy-sales", a, "SALES");
        var inspector = employee(admin, "legacy-inspect", a, "WAREHOUSE");
        String warehouseId = a.get("id").asString();
        var form = plan(warehouseId, box(1));
        form.put("items", List.of(box(1), Map.of("skuId", "8102", "unitMode", "PIECE",
                "inputQty", 1, "expectedOn", "2027-03-21")));
        String path = create(sales, form);
        admin.write("POST", path + "/reviews", decision(1, "APPROVED", ""), 201);
        var items = admin.read(path).get("items");
        String first = items.at("/0/id").asString();
        String second = items.at("/1/id").asString();
        var send = shipment(2, first, 1);
        send.put("items", List.of(Map.of("planItemId", first, "shippedQty", 1),
                Map.of("planItemId", second, "shippedQty", 1)));
        admin.write("POST", path + "/deliveries", send, 201);

        // 模拟旧批次混入异仓明细。只见首行和可见整批两种情况下，都不能变更任何库存或单据。
        jdbc.update("UPDATE supply_stock_plan_item SET receiving_warehouse_id = ? WHERE id = ?",
                b.get("id").asLong(), Long.valueOf(second));
        var ledger = inspector.read("supply/warehouses/" + warehouseId + "/inventory").get("ledger");
        assertThat(ledger.size()).isEqualTo(2);
        for (var entry : ledger) {
            boolean wrongWarehouse = entry.get("skuId").asString().equals("8102");
            assertThat(entry.get("sourcePlanNo").isNull()).isEqualTo(wrongWarehouse);
        }
        String arrival = path.replace("stock-plans", "arrivals");
        var lines = admin.read(arrival).get("deliveryItems");
        var line = inspector.read(arrival).at("/deliveryItems/0");
        String receive = receiptPath(arrival, line);
        inspector.write("POST", receive, receipt(3, line, 1, 0, ""), 409);
        var both = receipt(3, line, 1, 0, "");
        both.put("items", List.of(
                Map.of("deliveryItemId", lines.at("/0/id").asString(), "qualifiedQty", 1, "rejectedQty", 0),
                Map.of("deliveryItemId", lines.at("/1/id").asString(), "qualifiedQty", 1, "rejectedQty", 0)));
        admin.write("POST", receive, both, 409);
        var unchanged = admin.read(arrival);
        assertThat(unchanged.at("/plan/version").asLong()).isEqualTo(3);
        assertThat(unchanged.at("/deliveries/0/status").asString()).isEqualTo("SHIPPED");
        assertThat(unchanged.get("receipts").size()).isZero();
        inventory(warehouseId, 0, 1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM supply_inventory_ledger WHERE warehouse_id IN (?, ?)",
                Long.class, a.get("id").asLong(), b.get("id").asLong())).isEqualTo(2L);

        // 旧批次已经有乙仓的验收时，甲仓不能从批次反查乙仓人员、备注和凭证。
        long deliveryId = line.get("deliveryId").asLong();
        jdbc.update("""
                UPDATE supply_purchase_delivery SET photo_keys_json = JSON_ARRAY('legacy-photo') WHERE id = ?
                """, deliveryId);
        jdbc.update("""
                INSERT INTO supply_purchase_receipt
                    (id, receipt_no, delivery_id, warehouse_id, inspector_id, inspector_name, remark, inspected_at)
                VALUES (96101, 'TEST-RECEIPT-B', ?, ?, 1, '乙仓验收人员', '乙仓验收备注', UTC_TIMESTAMP(6))
                """, deliveryId, b.get("id").asLong());
        jdbc.update("""
                INSERT INTO supply_purchase_receipt_item
                    (id, receipt_id, delivery_item_id, sku_id, qualified_qty)
                VALUES (96102, 96101, ?, 8102, 1)
                """, lines.at("/1/id").asLong());
        var scoped = inspector.read(arrival);
        assertThat(scoped.get("receipts").size()).isZero();
        assertThat(scoped.get("receiptItems").size()).isZero();
        assertThat(scoped.at("/deliveries/0/photoKeys").size()).isZero();
        assertThat(scoped.toString()).doesNotContain("乙仓验收人员", "乙仓验收备注", "legacy-photo");
        assertThat(admin.read(arrival).at("/receipts/0/remark").asString()).isEqualTo("乙仓验收备注");
        String batches = "arrivals/batches?keyword=" + scoped.at("/deliveries/0/deliveryNo").asString();
        var visible = inspector.read(batches).at("/items/0");
        assertThat(visible.get("receivingWarehouseId").asString()).isEqualTo(warehouseId);
        assertThat(visible.get("itemCount").asInt()).isOne();
        assertThat(visible.get("qualifiedQty").asInt()).isZero();
        assertThat(inspector.read("arrivals/batches?keyword=CHECK-B").get("total").asInt()).isZero();
        assertThat(admin.read(batches).at("/items/0/receivingWarehouseId").isNull()).isTrue();
        assertThat(admin.read(batches + "&warehouseId=" + warehouseId).at("/items/0")).isEqualTo(visible);
    }

    @Test
    void planPagesUseCreationTimeThenDescendingId() throws Exception {
        var admin = admin();
        var target = warehouse(admin, "计划排序仓");
        var sales = employee(admin, "sort-sales", target, "SALES");
        String warehouseId = target.get("id").asString();
        for (int i = 0; i < 3; i++) {
            create(sales, plan(warehouseId, box(1)));
        }
        var ids = jdbc.queryForList("SELECT id FROM supply_stock_plan WHERE warehouse_id = ? ORDER BY id",
                Long.class, Long.valueOf(warehouseId));
        jdbc.update("""
                UPDATE supply_stock_plan SET created_at = IF(id = ?, '2026-01-02', '2026-01-01')
                WHERE warehouse_id = ?
                """, ids.getFirst(), Long.valueOf(warehouseId));
        String query = "stock-plans?warehouseId=" + warehouseId + "&size=1&page=";
        assertThat(sales.read(query + 1).at("/items/0/id").asLong()).isEqualTo(ids.getFirst());
        assertThat(sales.read(query + 2).at("/items/0/id").asLong()).isEqualTo(ids.getLast());
        assertThat(sales.read(query + 3).at("/items/0/id").asLong()).isEqualTo(ids.get(1));
    }

    @Test
    void partialReceiptRejectReplacementAndRetriesBookOnlyQualifiedPieces() throws Exception {
        var admin = admin();
        var target = warehouse(admin, "分批验收仓");
        var sales = employee(admin, "split-sales", target, "SALES");
        var inspector = employee(admin, "split-inspect", target, "WAREHOUSE");
        String warehouseId = target.get("id").asString();
        assertThat(sales.get("stock-plans?size=101").statusCode()).isEqualTo(400);
        assertThat(sales.get("stock-plans?page=0").statusCode()).isEqualTo(400);
        assertThat(sales.get("stock-plans?source=other").statusCode()).isEqualTo(400);
        assertThat(sales.get("stock-plans?shippedFrom=2026-12-12&shippedTo=2026-12-11").statusCode()).isEqualTo(400);
        assertThat(sales.get("stock-plans/summary?inspectedFrom=2026-12-12&inspectedTo=2026-12-11")
                .statusCode()).isEqualTo(400);
        sales.write("POST", "stock-plans", plan(warehouseId, box(Integer.MAX_VALUE)), 400);
        sales.write("POST", "stock-plans", plan(warehouseId, box(1.25)), 400);
        var invalidLine = new HashMap<>(box(1));
        invalidLine.put("expectedOn", "2027-02-30");
        sales.write("POST", "stock-plans", plan(warehouseId, invalidLine), 400);
        invalidLine.put("expectedOn", "2027-03-03");
        invalidLine.put("packQty", 10);
        sales.write("POST", "stock-plans", plan(warehouseId, invalidLine), 409);
        var duplicate = plan(warehouseId, box(1));
        duplicate.put("items", List.of(box(1), box(2)));
        sales.write("POST", "stock-plans", duplicate, 400);
        var form = plan(warehouseId, Map.of("skuId", "8101", "unitMode", "PIECE",
                "inputQty", 100, "expectedOn", "2027-03-17"));
        String path = create(sales, form);
        String arrival = path.replace("stock-plans", "arrivals");
        String filter = "?applicant=split&warehouseId=" + warehouseId;
        assertThat(sales.read("stock-plans" + filter + "&progress=WAITING").get("total").asInt()).isZero();
        admin.write("POST", path + "/reviews", decision(1, "APPROVED", ""), 201);
        assertThat(sales.read("stock-plans" + filter + "&progress=WAITING").get("total").asInt()).isOne();
        String item = admin.read(path).get("items").get(0).get("id").asString();
        String send = path + "/deliveries";
        jdbc.update("UPDATE supply_warehouse SET status = 'DISABLED' WHERE id = ?", Long.valueOf(warehouseId));
        admin.write("POST", send, shipment(2, item, 1), 404);
        jdbc.update("UPDATE supply_warehouse SET status = 'ENABLED' WHERE id = ?", Long.valueOf(warehouseId));
        var invalidEvidence = shipment(2, item, 60);
        invalidEvidence.put("photoKeys", List.of(key()));
        admin.write("POST", send, invalidEvidence, 400);
        assertThat(inspector.read(arrival).get("deliveries").size()).isZero();
        var shipment = shipment(2, item, 60);
        admin.write("POST", send, shipment, 201);
        shipment.put("version", 3);
        admin.write("POST", send, shipment, 409);
        admin.write("POST", send, shipment(3, item, 41), 409);
        admin.write("POST", send, shipment(3, item, 40), 201);
        var delivered = inspector.read(arrival).get("deliveryItems");
        var first = delivered.get(0);
        var second = delivered.get(1);
        String inspect = receiptPath(arrival, first);
        inspector.write("POST", inspect, receipt(4, first, 55, 5, ""), 400);
        inspector.write("POST", inspect, receipt(4, first, 56, 5, "破损"), 409);
        var accepted = receipt(4, first, 55, 5, "破损");
        race(inspector, inspect, accepted, accepted);
        var partial = inspector.read(arrival).get("plan");
        assertThat(partial.get("qualifiedQty").asInt()).isEqualTo(55);
        assertThat(partial.get("pendingQty").asInt()).isEqualTo(40);
        assertThat(partial.get("remainingQty").asInt()).isEqualTo(5);
        var day = Instant.parse(partial.get("inspectedAt").asString()).atZone(ZoneId.of("Asia/Shanghai"))
                .toLocalDate();
        String match = filter + "&source=MONTHLY&pendingOnly=true&remainingOnly=true"
                + "&shippedFrom=2026-12-10&shippedTo=2026-12-10&inspectedFrom=" + day + "&inspectedTo=" + day;
        for (String endpoint : List.of("stock-plans", "arrivals")) {
            assertThat(admin.read(endpoint + match).get("total").asInt()).isOne();
            assertThat(admin.read(endpoint + "/summary" + match).get("qualifiedQty").asInt()).isEqualTo(55);
            assertThat(excel(admin, endpoint + "/export" + match)).contains(partial.get("planNo").asString());
            assertThat(admin.read(endpoint + filter + "&source=URGENT").get("total").asInt()).isZero();
            assertThat(admin.read(endpoint + filter + "&shippedFrom=2026-12-11").get("total").asInt()).isZero();
            assertThat(admin.read(endpoint + filter + "&inspectedTo=" + day.minusDays(1)).get("total").asInt()).isZero();
        }
        inventory(warehouseId, 55, 40);
        String warehouse = "supply/warehouses/" + warehouseId;
        String lot = admin.read(warehouse + "/inventory").at("/lots/0/id").asString();
        var source = admin.read(warehouse + "/lots/" + lot + "/source");
        assertThat(source.get("shippedOn").asString()).isEqualTo("2026-12-10");
        assertThat(source.get("dispatchedAt").isNull()).isTrue();
        var rest = receipt(5, second, 20, 0, "");
        rest.put("requestKey", accepted.get("requestKey"));
        inspector.write("POST", receiptPath(arrival, second), rest, 409);
        rest.put("requestKey", key());
        inspector.write("POST", receiptPath(arrival, second), rest, 201);
        inventory(warehouseId, 75, 20);
        var pending = admin.read(warehouse + "/inventory").get("purchaseTransit");
        assertThat(pending.size()).isOne();
        assertThat(pending.at("/0/shippedQty").asInt()).isEqualTo(40);
        assertThat(pending.at("/0/inspectedQty").asInt()).isEqualTo(20);
        inspector.write("POST", receiptPath(arrival, second), receipt(6, second, 20, 0, ""), 201);
        inventory(warehouseId, 95, 0);
        admin.write("POST", send, shipment(7, item, 5), 201);
        var replacement = inspector.read(arrival).get("deliveryItems").get(2);
        inspector.write("POST", receiptPath(arrival, replacement), receipt(8, replacement, 5, 0, ""), 201);
        var completed = inspector.read(arrival);
        assertThat(completed.get("plan").get("progress").asString()).isEqualTo("COMPLETED");
        assertThat(completed.get("receipts").size()).isEqualTo(4);
        assertThat(completed.get("plan").get("remainingQty").asInt()).isZero();
        inventory(warehouseId, 100, 0);
        assertThat(jdbc.queryForObject("SELECT SUM(delta_available) FROM supply_inventory_ledger WHERE warehouse_id = ?",
                Long.class, Long.valueOf(warehouseId))).isEqualTo(100L);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_supplier_payable", Long.class)).isZero();
    }

    private void inventory(String warehouseId, int available, int transit) {
        var balance = jdbc.queryForMap(
                "SELECT available_qty, in_transit_qty FROM supply_warehouse_inventory WHERE warehouse_id = ? AND sku_id = 8101",
                Long.valueOf(warehouseId));
        assertThat(balance).containsEntry("available_qty", available).containsEntry("in_transit_qty", transit);
    }

    private static void race(Browser browser, String path, Object first, Object second) throws Exception {
        try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            var start = new CountDownLatch(1);
            var a = workers.submit(() -> {
                start.await();
                return browser.send(path, "POST", first);
            });
            var b = workers.submit(() -> {
                start.await();
                return browser.send(path, "POST", second);
            });
            start.countDown();
            var left = a.get();
            var right = b.get();
            assertThat(List.of(left.statusCode(), right.statusCode())).as(left.body() + " / " + right.body())
                    .containsExactlyInAnyOrder(201, 409);
        }
    }

    private Browser admin() throws Exception {
        var browser = new Browser();
        browser.login("developer", BOOTSTRAP, 200);
        return browser;
    }

    private Browser employee(Browser admin, String username, JsonNode target, String role) throws Exception {
        admin.write("POST", "system/accounts", account(username, target.get("iamUnitId").asLong(), role), 201);
        var browser = new Browser();
        browser.login(username, EMPLOYEE_PASSWORD, 200);
        return browser;
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    private static String create(Browser owner, Object form) throws Exception {
        return "stock-plans/" + owner.write("POST", "stock-plans", form, 201).get("id").asString();
    }

    private static Map<String, Object> plan(String warehouseId, Object item) {
        return new HashMap<>(Map.of("requestKey", key(), "submit", true, "planMonth", "2027-03",
                "warehouseId", warehouseId, "deliveryAddress", "本单地址", "items", List.of(item)));
    }

    private static Map<String, Object> box(Number quantity) {
        return Map.of("skuId", "8101", "unitMode", "BOX", "inputQty", quantity, "expectedOn", "2027-03-17");
    }

    private static Map<String, Object> decision(int version, String decision, String comment) {
        return Map.of("version", version, "requestKey", key(), "decision", decision, "comment", comment);
    }

    private static Map<String, Object> shipment(int version, String item, int qty) {
        return new HashMap<>(Map.of("version", version, "requestKey", key(), "carrierName", "验证物流",
                "trackingNo", "TRACK-" + key(), "shippedOn", "2026-12-10",
                "items", List.of(Map.of("planItemId", item, "shippedQty", qty))));
    }

    private static String receiptPath(String arrival, JsonNode line) {
        return arrival + "/deliveries/" + line.get("deliveryId").asString() + "/receipts";
    }

    private static Map<String, Object> receipt(int version, JsonNode line, int qualified, int rejected, String remark) {
        return new HashMap<>(Map.of("version", version, "requestKey", key(), "remark", remark,
                "items", List.of(Map.of("deliveryItemId", line.get("id").asString(),
                "qualifiedQty", qualified, "rejectedQty", rejected))));
    }
}
