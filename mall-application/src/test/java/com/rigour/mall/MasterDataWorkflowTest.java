package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MasterDataWorkflowTest extends AdminHttpTestSupport {
    private static final String CATEGORY = "catalog/categories";
    private static final String PRODUCT = "catalog/products";
    private static final String SUPPLIER = "supply/suppliers";
    private final Browser admin = new Browser();

    @BeforeEach
    void login() throws Exception {
        admin.login("developer", BOOTSTRAP, 200);
        jdbc.update("INSERT IGNORE INTO supply_supplier (id, supplier_code, name, enabled, cooperation_status) "
                + "VALUES (8120, 'CHECK-SUPPLIER', '品类测试供应商', 1, 'COOPERATING')");
    }

    private Map<String, Object> category(String name) {
        return new HashMap<>(Map.of("name", name, "shortName", name, "alias", "别名", "iconKey", "images/cloth.jpg",
                "description", "品类说明", "sortOrder", 0, "defaultSupplierId", "8120", "status", "DRAFT"));
    }

    @Test
    void categoryRequiresEightFieldsAndGeneratesIdentifiers() throws Exception {
        var data = category("赛事台呢");
        for (var key : data.keySet()) {
            var incomplete = new HashMap<>(data);
            incomplete.remove(key);
            admin.write("POST", CATEGORY, incomplete, 400);
        }
        var created = admin.write("POST", CATEGORY, data, 201);
        String id = created.get("id").asString();
        assertThat(created.get("code").asString()).isEqualTo("CAT" + id);
        var saved = admin.read(CATEGORY + "/" + id);
        assertThat(saved.get("code").asString()).isEqualTo(created.get("code").asString());
        assertThat(saved.get("published").asBoolean()).isFalse();
        assertThat(saved.get("defaultSupplierId").asString()).isEqualTo("8120");
    }

    @Test
    void disabledOptionsAreOnlyValidOnExistingRecords() throws Exception {
        String path = "system/dicts/manage/11/items";
        var item = Map.of("code", "TEST_TYPE", "label", "测试类型", "enabled", true, "sortOrder", 50);
        String id = admin.write("POST", path, item, 200).get("id").asString();
        admin.write("POST", path, item, 409);
        var payload = Map.of("name", "原档案", "supplierType", "TEST_TYPE");
        String supplierId = admin.write("POST", SUPPLIER, payload, 201).get("supplier").get("id").asString();
        var disabled = Map.of("version", 1, "code", "TEST_TYPE", "label", "旧类型", "enabled", false, "sortOrder", 50);
        admin.write("PUT", path + "/" + id, disabled, 200);
        admin.write("PUT", path + "/" + id, disabled, 409);
        assertThat(admin.read("system/dicts?codes=supplier_type").toString()).doesNotContain("TEST_TYPE");
        assertThat(admin.read("system/dicts?codes=supplier_type&history=true").toString()).contains("旧类型");
        admin.write("POST", SUPPLIER, Map.of("name", "新档案", "supplierType", "TEST_TYPE"), 400);
        admin.write("PUT", SUPPLIER + "/" + supplierId,
                Map.of("name", "允许改名", "version", 1, "supplierType", "TEST_TYPE"), 200);
    }

    @Test
    void supplierCooperationExcludesPendingReview() throws Exception {
        admin.write("POST", SUPPLIER, Map.of("name", "无效合作状态", "cooperationStatus", "PENDING_REVIEW"), 400);
        assertThat(admin.get(SUPPLIER + "?cooperationStatus=PENDING_REVIEW").statusCode()).isEqualTo(400);
        assertThat(admin.read("system/dicts?codes=supplier_status&history=true").toString())
                .contains("COOPERATING", "PAUSED").doesNotContain("PENDING_REVIEW");
    }

    @Test
    void supplierValidationAlsoAppliesToDirectRequests() throws Exception {
        admin.write("POST", SUPPLIER, Map.of("name", " "), 400);
        admin.write("POST", SUPPLIER, Map.of("name", "无关联", "mainCategoryName", "虚构品类"), 400);
        admin.write("POST", SUPPLIER, Map.of("name", "账期错误", "settlementMode", "月结 30 天", "settlementDays", 15), 400);
        admin.write("POST", SUPPLIER, Map.of("name", "联系人错误", "contacts",
                List.of(Map.of("contactName", "测试", "phone", "123"))), 400);
        admin.write("POST", SUPPLIER, Map.of("name", "缺报价", "shortName", "测试", "creditCode", "913100000000000001",
                "enabled", true, "cooperationStatus", "COOPERATING"), 400);
    }

    @Test
    void renamePreservesHiddenFieldsAndRejectsCycles() throws Exception {
        var top = admin.write("POST", CATEGORY, category("一级"), 201).get("id").asString();
        var childData = category("子类");
        childData.put("parentId", top);
        childData.put("defaultCreditTermCode", "NET30");
        var child = admin.write("POST", CATEGORY, childData, 201).get("id").asString();
        var updated = admin.write("PUT", CATEGORY + "/" + child, Map.of("version", 1, "name", "改名"), 200);
        assertThat(updated.get("parentId").asString()).isEqualTo(top);
        assertThat(updated.get("level").asInt()).isEqualTo(2);
        assertThat(updated.get("defaultCreditTermCode").asString()).isEqualTo("NET30");
        String root = admin.write("POST", CATEGORY, category("新上级"), 201).get("id").asString();
        admin.write("PUT", CATEGORY + "/" + top, Map.of("version", 1, "name", "一级", "parentId", root), 200);
        assertThat(admin.read(CATEGORY + "/" + child).get("level").asInt()).isEqualTo(3);
        admin.write("PUT", CATEGORY + "/" + top, Map.of("version", 2, "name", "一级", "parentId", child), 400);
        var conflict = category("冲突");
        conflict.put("published", true);
        admin.write("POST", CATEGORY, conflict, 400);
        var supplier = admin.write("POST", SUPPLIER, Map.of("name", "测试", "shortName", "测试",
                "provinceCode", "110000", "cityCode", "110100"), 201).get("supplier");
        var saved = admin.write("PUT", SUPPLIER + "/" + supplier.get("id").asString(),
                Map.of("version", 1, "name", "改名", "shortName", "测试"), 200).get("supplier");
        assertThat(saved.get("provinceCode").asString()).isEqualTo("110000");
        assertThat(saved.get("cityCode").asString()).isEqualTo("110100");
    }

    @Test
    void editorCannotChangeStatusThroughSave() throws Exception {
        admin.write("POST", "system/roles", Map.of("code", "MASTER_EDITOR", "name", "主档编辑", "enabled", true,
                "grants", List.of(grant("categories","ALL"), grant("categories.edit","ALL"),
                        grant("products","ALL"), grant("products.edit","ALL"),
                        grant("suppliers","ALL"), grant("suppliers.edit","ALL"))), 201);
        admin.write("POST", "system/accounts", account("master-editor", 1L, "MASTER_EDITOR"), 201);
        var editor = new Browser();
        editor.login("master-editor", EMPLOYEE_PASSWORD, 200);
        var data = category("权限测试");
        data.put("status", "ENABLED");
        String category = CATEGORY + "/" + admin.write("POST", CATEGORY, data, 201).get("id").asString();
        editor.write("PUT", category, Map.of("version",1,"name","权限测试","published",true), 403);
        editor.write("PUT", category, Map.of("version",1,"name","允许改名"), 200);
        String supplier = SUPPLIER + "/" + admin.write("POST", SUPPLIER, Map.of("name","权限测试",
                "shortName","权限测试"), 201).get("supplier").get("id").asString();
        var initial = admin.read(supplier).get("supplier");
        assertThat(initial.get("cooperationStatus").asString()).isEqualTo("PAUSED");
        assertThat(initial.get("enabled").asBoolean()).isFalse();
        editor.write("PUT", supplier, Map.of("version",1,"name","权限测试","cooperationStatus","COOPERATING"), 403);
        editor.write("PUT", supplier, Map.of("version",1,"name","允许改名","cooperationStatus","PAUSED"), 200);
        editor.write("PUT", PRODUCT + "/8110", Map.of("version",1,"unitName","件","categoryId",8100,
                "name","权限测试","masterStatus","DISCONTINUED"), 403);
        editor.write("PUT", PRODUCT + "/8110", Map.of("version", 1, "categoryId", 8100,
                "name", "移除规格", "skus", List.of(Map.of("id", 8101, "specSummary", "标准", "basePrice", 10))), 403);
        assertThat(editor.get("master-data/products/export").statusCode()).isEqualTo(403);
        assertThat(editor.get("master-data/suppliers/template").statusCode()).isEqualTo(403);
        assertThat(editor.read(PRODUCT + "/stock").get("available").asBoolean()).isFalse();
        assertThat(admin.read(PRODUCT + "/8110").get("product").get("version").asInt()).isEqualTo(1);
    }

    @Test
    void invalidSelectionCannotReplaceSkuOrEnterListing() throws Exception {
        var data = category("未发布");
        data.put("status", "ENABLED");
        var category = admin.write("POST", CATEGORY, data, 201);
        var sku = Map.of("specSummary","规格","basePrice",10,"piecesPerBox",1,"saleUom","PIECE","minSaleQty",1);
        admin.write("POST", PRODUCT, Map.of("unitName","件","name","不应新增","categoryId",category.get("id").asString(),
                "skus",List.of(sku)), 400);
        admin.write("POST", PRODUCT, Map.of("name","无有效规格","unitName","件","categoryId",8100,"enabled",true,
                "masterStatus","ACTIVE","skus",List.of(Map.of("specSummary","规格","basePrice",10,"piecesPerBox",1,"saleUom","PIECE","minSaleQty",1,"status","DISABLED"))), 400);
        admin.write("PUT", PRODUCT + "/8110", Map.of("name","错误规格","unitName","件","categoryId",8100,"version",1,
                "skus",List.of(Map.of("id",999999,"specSummary","规格","basePrice",10,"piecesPerBox",1,"saleUom","PIECE","minSaleQty",1))), 400);
        assertThat(admin.read(PRODUCT + "/8110").get("skus").size()).isEqualTo(2);
    }

    @Test
    void changingContactsKeepsBothSkuPricesAndScope() throws Exception {
        var command = new java.util.HashMap<String, Object>();
        command.put("name", "报价回归");
        command.put("shortName", "报价");
        command.put("cooperationStatus", "COOPERATING");
        command.put("enabled", true);
        command.put("creditCode", "913100000000000001");
        admin.write("POST", SUPPLIER, command, 400);
        command.put("offers", List.of(Map.of("spuId", 8110, "supplyPrice", 220, "quoteUnit", "件", "supplyCycleDays", 7, "validTo", "2001-01-01")));
        admin.write("POST", SUPPLIER, command, 400);
        command.put("offers", List.of(
                Map.of("spuId", 8110, "skuId", 8101, "supplyPrice", 220, "quoteUnit", "件", "supplyCycleDays", 7, "validTo", "2099-01-01"),
                Map.of("spuId", 8110, "skuId", 8102, "supplyPrice", 110, "quoteUnit", "件", "supplyCycleDays", 7, "validTo", "2099-01-01")));
        var inserted = admin.write("POST", SUPPLIER, command, 201);
        var id = inserted.get("supplier").get("id").asString();
        String url = SUPPLIER + "/" + id;
        command.put("version", 1);
        command.put("contacts", List.of(Map.of("contactName", "新联系人", "phone", "13000000000", "isDefault", true)));
        var offers = inserted.get("offers");
        var rows = new java.util.ArrayList<Map<String, Object>>();
        for (var row : offers) {
            rows.add(Map.of("id", row.get("id").asString(), "spuId", 8110, "skuId", row.get("skuId").asString(),
                    "supplyPrice", row.get("supplyPrice").asInt(), "quoteUnit", "件", "supplyCycleDays", 7, "validTo", "2099-01-01",
                    "minOrderQty", 1, "enabled", true));
        }
        command.put("offers", rows);
        var saved = admin.write("PUT", url, command, 200);
        assertThat(saved.get("offers")).isEqualTo(offers);
        assertThat(saved.get("offers").get(0).get("skuId").asString()).isEqualTo("8101");
        command.put("version", 2);
        command.put("offers", List.of(Map.of("spuId", 8110, "supplyPrice", 220, "quoteUnit", "件", "supplyCycleDays", 7, "validTo", "2099-01-01")));
        admin.write("PUT", url, command, 400);
        assertThat(admin.read(url).get("offers")).isEqualTo(offers);
        assertThat(admin.read(PRODUCT + "/supplier-matches?productId=8110").toString()).contains(id);
        var binding = category("绑定测试");
        binding.put("defaultSupplierId", id);
        admin.write("POST", CATEGORY, binding, 201);
        admin.write("DELETE", url + "?version=2", null, 409);
        admin.write("PUT", url + "/status", Map.of("version", 2, "enabled", false, "cooperationStatus", "PAUSED"), 200);
        binding.put("name", "停用后不可绑定");
        admin.write("POST", CATEGORY, binding, 400);
        assertThat(admin.read(PRODUCT + "/supplier-matches?productId=8110").toString()).doesNotContain(id);
    }

    @Test
    void mainCategoryTracksRenameAndCannotBeDeleted() throws Exception {
        var category = admin.write("POST", CATEGORY, category("球杆"), 201);
        String path = CATEGORY + "/" + category.get("id").asString();
        var supplier = admin.write("POST", SUPPLIER, Map.of("name", "主品类测试",
                "mainCategoryCode", category.get("code").asString()), 201).get("supplier");
        admin.write("PUT", path, Map.of("version", 1, "name", "赛事球杆"), 200);
        var detail = admin.read(SUPPLIER + "/" + supplier.get("id").asString());
        assertThat(detail.get("supplier").get("mainCategoryName").asString()).isEqualTo("赛事球杆");
        admin.write("DELETE", path + "?version=2", null, 409);
    }

    @Test
    void nullAndZeroCostStayDistinctAfterRename() throws Exception {
        var product = admin.write("POST", PRODUCT, Map.of("unitName", "件", "name", "成本测试", "categoryId", 8100, "skus", List.of(
                Map.of("specSummary", "未知", "basePrice", 20, "piecesPerBox", 1, "saleUom", "PIECE", "minSaleQty", 1),
                Map.of("specSummary", "零", "basePrice", 20, "piecesPerBox", 1, "saleUom", "PIECE", "minSaleQty", 1, "costPrice", 0),
                Map.of("specSummary", "正", "basePrice", 20, "piecesPerBox", 1, "saleUom", "PIECE", "minSaleQty", 1, "costPrice", 8))), 201);
        var skus = product.get("skus");
        var data = new java.util.ArrayList<Map<String, Object>>();
        for (var sku : skus) {
            var row = new java.util.HashMap<String, Object>();
            row.put("id", sku.get("id").asString());
            row.put("specSummary", sku.get("specSummary").asString());
            row.put("basePrice", 20);
            row.put("piecesPerBox", 1);
            row.put("saleUom", "PIECE");
            row.put("minSaleQty", 1);
            if (!sku.get("costPrice").isNull()) row.put("costPrice", sku.get("costPrice").asInt());
            data.add(row);
        }
        var saved = admin.write("PUT", PRODUCT + "/" + product.get("product").get("id").asString(),
                Map.of("unitName", "件", "name", "成本改名", "version", 1, "categoryId", 8100, "skus", data), 200).get("skus");
        assertThat(saved.get(0).get("costPrice").isNull()).isTrue();
        assertThat(saved.get(1).get("costPrice").asInt()).isZero();
        assertThat(saved.get(2).get("costPrice").asInt()).isEqualTo(8);
    }

    @Test
    void workbookRollbackDraftAndFilteredExport() throws Exception {
        String base = "master-data/products/";
        var token = admin.write("POST", "auth/login", Map.of("username", "developer", "password", BOOTSTRAP), 200)
                .get("accessToken").asString();
        try (var book = new XSSFWorkbook(new ByteArrayInputStream(admin.download(base + "template").body()))) {
            var sheet = book.getSheetAt(0);
            for (int i = 1; i <= 2; i++) {
                var row = sheet.createRow(i);
                row.createCell(0).setCellValue("导入主档" + i);
                row.createCell(1).setCellValue("CHECK");
                row.createCell(2).setCellValue("件");
                row.createCell(3).setCellValue("标准");
                row.createCell(4).setCellValue(i == 1 ? 12 : -1);
            }
            var invalid = upload(token, book);
            assertThat(invalid.statusCode()).isEqualTo(400);
            assertThat(invalid.body()).contains("第 3 行");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM catalog_spu WHERE name LIKE '导入主档%'", Long.class))
                    .isZero();
            sheet.getRow(2).getCell(4).setCellValue(30);
            var bytes = new ByteArrayOutputStream();
            book.write(bytes);
            assertThat(upload(token, bytes.toByteArray()).statusCode()).isEqualTo(200);
            var repeated = upload(token, bytes.toByteArray());
            assertThat(repeated.statusCode()).isEqualTo(200);
            assertThat(repeated.body()).contains("\"created\":0");
        }
        try (var out = new XSSFWorkbook(new ByteArrayInputStream(
                admin.download(base + "export?masterStatus=DRAFT&keyword=%E5%AF%BC%E5%85%A5").body()))) {
            assertThat(out.getSheetAt(0).getLastRowNum()).isEqualTo(2);
            assertThat(out.getSheetAt(0).getRow(1).getCell(7).getStringCellValue()).isEqualTo("草稿");
        }
    }

    private HttpResponse<String> upload(String token, XSSFWorkbook book) throws Exception {
        var bytes = new ByteArrayOutputStream();
        book.write(bytes);
        return upload(token, bytes.toByteArray());
    }

    private HttpResponse<String> upload(String token, byte[] content) throws Exception {
        var body = new ByteArrayOutputStream();
        body.write(("--batch\r\nContent-Disposition: form-data; name=\"file\"; filename=\"test.xlsx\"\r\n"
                + "Content-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(content);
        body.write("\r\n--batch--\r\n".getBytes(StandardCharsets.UTF_8));
        var request = HttpRequest.newBuilder(uri("master-data/products/import"))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "multipart/form-data; boundary=batch")
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build();
        try (var client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }
}
