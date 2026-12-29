package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class WarehouseWorkflowTest extends AdminHttpTestSupport {
    private static final String ROOT = "supply/warehouses";

    private Browser admin() throws Exception {
        var admin = new Browser();
        admin.login("developer", BOOTSTRAP, 200);
        return admin;
    }

    private String key() {
        return UUID.randomUUID().toString();
    }

    private String path(JsonNode w) {
        return ROOT + "/" + w.get("id").asString();
    }

    private long unit(JsonNode w) {
        return Long.parseLong(w.get("iamUnitId").asString());
    }

    private JsonNode stock(Browser user, JsonNode w) throws Exception {
        return user.read(path(w) + "/inventory");
    }

    private Map<String, Object> receive(int qty) {
        return Map.of("requestKey", key(), "items", List.of(
                Map.of("skuId", "8101", "inputUnit", "BOX", "inputQty", qty, "packQty", 12)));
    }

    private Map<String, Object> transfer(JsonNode target, List<?> rows) {
        return Map.of("requestKey", key(), "targetWarehouseId", target.get("id").asString(),
                "carrierName", "测试物流", "trackingNo", "TEST-01", "items", rows);
    }

    private Map<String, Object> lot(JsonNode source, int qty) {
        return Map.of("lotId", source.get("id").asString(), "version", source.get("version").asLong(), "qty", qty);
    }

    private Browser operator(Browser admin, String username, JsonNode warehouse) throws Exception {
        admin.write("POST", "system/accounts", account(username, unit(warehouse), "WAREHOUSE"), 201);
        var browser = new Browser();
        browser.login(username, EMPLOYEE_PASSWORD, 200);
        return browser;
    }

    @Test
    void warehousePagesAndLotsUseCreationAndReceiptTimesBeforeIds() throws Exception {
        var admin = admin();
        var first = warehouse(admin, "时序甲仓");
        var second = warehouse(admin, "时序乙仓");
        jdbc.update("UPDATE supply_warehouse SET created_at = '2026-01-01' WHERE id = ?", second.get("id").asLong());
        jdbc.update("UPDATE supply_warehouse SET created_at = '2026-01-02' WHERE id = ?", first.get("id").asLong());
        String query = ROOT + "?keyword=时序&size=1&page=";
        assertThat(admin.read(query + 1).at("/items/0/id")).isEqualTo(first.get("id"));
        assertThat(admin.read(query + 2).at("/items/0/id")).isEqualTo(second.get("id"));

        admin.write("POST", path(first) + "/receipts", receive(1), 201);
        admin.write("POST", path(first) + "/receipts", receive(2), 201);
        jdbc.update("""
                UPDATE supply_inventory_lot SET received_at = IF(input_qty = 1, '2026-01-02', '2026-01-01')
                WHERE warehouse_id = ?
                """, first.get("id").asLong());
        assertThat(stock(admin, first).at("/lots/0/inputQty").asInt()).isOne();
    }

    @Test
    void onlyAuthorizedUnusedWarehousesCanBeSoftDeleted() throws Exception {
        var admin = admin();
        var unused = warehouse(admin, "误建待删仓");
        var used = warehouse(admin, "保留业务仓");
        var user = operator(admin, "no-delete", unused);
        String deletion = path(unused) + "?version=1";
        user.write("DELETE", deletion, null, 403);
        admin.write("DELETE", path(unused) + "?version=9", null, 409);
        admin.write("POST", path(used) + "/receipts", receive(1), 201);
        admin.write("DELETE", path(used) + "?version=1", null, 409);
        assertThat(stock(admin, used).get("lots").size()).isOne();
        admin.write("DELETE", deletion, null, 204);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM supply_warehouse
                WHERE id = ? AND deleted = 1 AND status = 'DISABLED'
                """, Long.class, unused.get("id").asLong())).isOne();
        assertThat(admin.get(ROOT + "/by-unit/" + unit(unused)).statusCode()).isEqualTo(404);
        assertThat(admin.read(ROOT + "?keyword=误建待删仓").get("total").asLong()).isZero();
        assertThat(user.read("auth/me").toString()).doesNotContain("误建待删仓");
        admin.write("POST", path(unused) + "/receipts", receive(1), 404);
    }

    @Test
    void bothHeaderAndActualReceivingWarehouseAreProtectedFromDeletion() throws Exception {
        var admin = admin();
        var header = warehouse(admin, "备货表头仓");
        var receiver = warehouse(admin, "异地实收仓");
        var line = Map.of("skuId", "8101", "unitMode", "BOX", "inputQty", 1,
                "expectedOn", "2027-03-19", "receivingWarehouseId", receiver.get("id").asString());
        admin.write("POST", "stock-plans", Map.of("requestKey", key(), "submit", true,
                "planMonth", "2027-03", "warehouseId", header.get("id").asString(), "items", List.of(line)), 201);
        admin.write("DELETE", path(header) + "?version=1", null, 409);
        admin.write("DELETE", path(receiver) + "?version=1", null, 409);
    }

    @Test
    void stockedCategoriesUseCodesAndHistoricalProductUnitsUseLabels() throws Exception {
        var admin = admin();
        var local = warehouse(admin, "同名品类仓");
        jdbc.update("""
                INSERT INTO sys_dict_item (id, dict_type_id, dict_code, item_code, item_label, sort_order, enabled)
                VALUES (94300, 20, 'product_unit', 'UNIT_HIST', '支', 100, 0)
                """);
        jdbc.update("""
                INSERT INTO catalog_category (id, code, name, status, published)
                VALUES (94301, 'CHECK-OTHER', '验证品类', 'ENABLED', 1)
                """);
        jdbc.update("""
                INSERT INTO catalog_spu (id, code, name, category_code, master_status, unit_name)
                VALUES (94302, 'HIST-GOODS', '历史商品', 'CHECK-OTHER', 'ACTIVE', 'UNIT_HIST')
                """);
        jdbc.update("""
                INSERT INTO catalog_sku (id, product_code, sku_code, spec_summary, base_price, pieces_per_box)
                VALUES (94303, 'HIST-GOODS', 'HIST-SKU', '旧款', 10, 8)
                """);
        jdbc.update("""
                INSERT INTO supply_warehouse_inventory (id, warehouse_id, sku_id, available_qty)
                VALUES (94304, ?, 8101, 1), (94305, ?, 94303, 2)
                """, local.get("id").asLong(), local.get("id").asLong());
        var detail = admin.read(ROOT + "/by-unit/" + unit(local));
        assertThat(detail.get("categoryCount").asInt()).isEqualTo(2);
        var skus = stock(admin, local).get("skus");
        var labels = new HashMap<String, String>();
        for (var sku : skus) {
            labels.put(sku.get("skuCode").asString(), sku.path("unitLabel").asString());
        }
        assertThat(labels).containsEntry("HIST-SKU", "支");
    }

    @Test
    void pendingActivitiesUseWarehouseLinesEvenWithoutStockAndKeepGiftsSeparate() throws Exception {
        var admin = admin();
        var local = warehouse(admin, "出库明细仓");
        var other = warehouse(admin, "异地发货仓");
        jdbc.update("""
                INSERT INTO supply_fulfillment_task (id, task_no, order_no, warehouse_id, status)
                VALUES (94201, 'LINE-LOCAL', 'DD253650447837593011', ?, 'PENDING'),
                       (94202, 'LINE-OTHER', 'DD253650447837593011', ?, 'PENDING'),
                       (94203, 'LINE-PART', 'DD253650447837593012', ?, 'PARTIAL_SHIPPED')
                """, local.get("id").asLong(), other.get("id").asLong(), local.get("id").asLong());
        jdbc.update("""
                INSERT INTO supply_fulfillment_line
                    (id, task_id, item_kind, source_line_id, sku_id, sku_code, product_name,
                     quantity, reserved_qty, shipped_qty, deleted)
                VALUES (94211, 94201, 'SALE', 11, 8101, 'CHECK-A', '接单品名', 6, 0, 0, 0),
                       (94212, 94201, 'GIFT', 11, 8101, 'CHECK-A', '同规格赠品', 1, 1, 0, 0),
                       (94213, 94202, 'SALE', 12, 8102, 'CHECK-B', '异仓品名', 9, 0, 0, 0),
                       (94214, 94201, 'SALE', 13, 8102, 'CHECK-B', '已删品名', 9, 0, 0, 1),
                       (94215, 94203, 'SALE', 14, 8101, 'CHECK-A', '部分发货', 7, 2, 3, 0)
                """);
        var data = stock(admin, local);
        assertThat(data.get("balances").size()).isZero();
        assertThat(data.get("activities").size()).isEqualTo(3);
        assertThat(data.get("skus").size()).isEqualTo(1);
        assertThat(data.get("skus").get(0).get("skuCode").asString()).isEqualTo("CHECK-A");
        assertThat(data.get("skus").get(0).get("categoryCode").asString()).isEqualTo("CHECK");
        assertThat(data.toString()).doesNotContain("异仓品名", "已删品名", "LINE-OTHER");
        var lines = new HashMap<String, JsonNode>();
        for (var row : data.get("activities")) {
            assertThat(row.get("skuId").asString()).isEqualTo("8101");
            assertThat(row.get("lineId").isString()).isTrue();
            lines.put(row.get("lineId").asString(), row);
        }
        assertThat(lines.get("94211").get("orderNo").asString()).isEqualTo("DD253650447837593011");
        assertThat(lines.get("94211").get("itemKind").asString()).isEqualTo("SALE");
        assertThat(lines.get("94211").at("/taskLine/productName").asString()).isEqualTo("接单品名");
        assertThat(lines.get("94211").at("/taskLine/shortageQty").asInt()).isEqualTo(6);
        assertThat(lines.get("94212").get("itemKind").asString()).isEqualTo("GIFT");
        assertThat(lines.get("94212").at("/taskLine/reservedQty").asInt()).isEqualTo(1);
        assertThat(lines.get("94212").at("/taskLine/taskAvailable").asBoolean()).isTrue();
        var partial = lines.get("94215").get("taskLine");
        assertThat(partial.get("shortageQty").asInt()).isEqualTo(2);
        assertThat(partial.get("shippedQty").asInt()).isEqualTo(3);
        assertThat(partial.get("taskAvailable").asBoolean()).isFalse();

        jdbc.update("UPDATE supply_fulfillment_line SET item_kind = 'UNKNOWN' WHERE id = 94215");
        jdbc.update("""
                INSERT INTO supply_shipment (id, shipment_no, task_id, order_no, warehouse_id, status, shipped_at)
                VALUES (94221, 'LINE-SENT', 94203, 'DD253650447837593012', ?, 'SHIPPED', UTC_TIMESTAMP(6))
                """, local.get("id").asLong());
        jdbc.update("""
                INSERT INTO supply_shipment_item (id, shipment_id, order_item_id, order_gift_id, sku_id, is_gift, shipped_qty)
                VALUES (94222, 94221, 14, NULL, 8101, 0, 1),
                       (94223, 94221, NULL, 14, 8101, 1, 1),
                       (94224, 94221, NULL, 15, 8101, 2, 1)
                """);
        lines.clear();
        for (var row : stock(admin, local).get("activities")) {
            lines.put(row.get("lineId").asString(), row);
        }
        assertThat(lines.get("94222").get("itemKind").asString()).isEqualTo("SALE");
        assertThat(lines.get("94223").get("itemKind").asString()).isEqualTo("GIFT");
        assertThat(lines.get("94224").get("itemKind").isNull()).isTrue();
        assertThat(lines.get("94224").get("qty").asInt()).isOne();
        assertThat(lines.get("94215").get("itemKind").isNull()).isTrue();
        assertThat(lines.get("94215").at("/taskLine/quantity").asInt()).isEqualTo(7);
    }

    @Test
    void warehouseActivitiesOnlyExposeTheirOwnOrdersShipmentsInvoicesAndReturns() throws Exception {
        var admin = admin();
        var local = warehouse(admin, "履约本仓");
        var remote = warehouse(admin, "履约异仓");
        var viewer = operator(admin, "activity-reader", local);
        long here = local.get("id").asLong();
        long there = remote.get("id").asLong();
        // 分仓测试数据只关联虚构单号，两个仓的商品相同，不能通过商品号串到另一仓的开票或退货。
        jdbc.update("""
                INSERT INTO supply_fulfillment_task (id, task_no, order_no, warehouse_id, status)
                VALUES (93101, 'LOCAL-TASK', 'DD253650447837593001', ?, 'PARTIAL_SHIPPED'),
                       (93102, 'OTHER-TASK', 'DD253650447837593002', ?, 'PARTIAL_SHIPPED')
                """, here, there);
        jdbc.update("""
                INSERT INTO supply_shipment
                    (id, shipment_no, task_id, order_no, warehouse_id, status, shipped_at)
                VALUES (93201, 'LOCAL-SENT', 93101, 'DD253650447837593001', ?, 'SHIPPED', UTC_TIMESTAMP(6)),
                       (93202, 'LOCAL-SIGNED', 93101, 'DD253650447837593001', ?, 'DELIVERED', UTC_TIMESTAMP(6)),
                       (93203, 'OTHER-SENT', 93102, 'DD253650447837593002', ?, 'DELIVERED', UTC_TIMESTAMP(6))
                """, here, here, there);
        jdbc.update("""
                INSERT INTO supply_shipment_item (id, shipment_id, order_item_id, sku_id, shipped_qty)
                VALUES (93301, 93201, 93011, 8101, 2), (93302, 93202, 93011, 8101, 5),
                       (93303, 93203, 93012, 8101, 3)
                """);
        jdbc.update("""
                INSERT INTO finance_invoice_request (id, request_no, user_no, invoice_type, title, total_amount)
                VALUES (93401, 'KP93411', 'MEMBER-31', 'VAT_NORMAL', '测试票一', 15),
                       (93402, 'KP93412', 'MEMBER-32', 'VAT_NORMAL', '测试票二', 20)
                """);
        jdbc.update("""
                INSERT INTO finance_invoice_order (id, request_no, order_no, applied_amount)
                VALUES (93501, 'KP93411', 'DD253650447837593001', 15),
                       (93502, 'KP93412', 'DD253650447837593002', 20)
                """);
        jdbc.update("""
                INSERT INTO aftersale_request
                    (id, aftersale_no, order_no, user_no, aftersale_type, reason_code, status)
                VALUES (93601, 'LOCAL-AFTER', 'DD253650447837593001', 'MEMBER-31', 'RETURN_REFUND', 'DAMAGED', 'RETURNING'),
                       (93602, 'LOCAL-RETURN', 'DD253650447837593001', 'MEMBER-31', 'RETURN_REFUND', 'DAMAGED', 'COMPLETED'),
                       (93603, 'OTHER-RETURN', 'DD253650447837593002', 'MEMBER-32', 'RETURN_REFUND', 'DAMAGED', 'COMPLETED')
                """);
        jdbc.update("""
                INSERT INTO aftersale_request_item
                    (id, aftersale_no, order_item_id, shipment_no, sku_code, applied_qty, warehouse_received_qty)
                VALUES (93701, 'LOCAL-AFTER', 93011, 'LOCAL-SIGNED', 'CHECK-A', 1, 0),
                       (93702, 'LOCAL-RETURN', 93011, 'LOCAL-SIGNED', 'CHECK-A', 2, 2),
                       (93703, 'OTHER-RETURN', 93012, 'OTHER-SENT', 'CHECK-A', 1, 1)
                """);
        jdbc.update("UPDATE supply_shipment SET carrier_name = '测试快运', tracking_no = 'EXP-31' WHERE id = 93201");
        var data = stock(viewer, local);
        var activities = data.get("activities");
        var statuses = new ArrayList<String>();
        for (JsonNode entry : activities) {
            statuses.add(entry.get("status").asString());
            if ("LOCAL-TASK".equals(entry.get("no").asString())) {
                assertThat(entry.path("taskLine").isNull() || entry.path("taskLine").isMissingNode()).isTrue();
            }
            if ("LOCAL-SENT".equals(entry.get("no").asString())) {
                assertThat(entry.get("carrierName").asString()).isEqualTo("测试快运");
                assertThat(entry.get("trackingNo").asString()).isEqualTo("EXP-31");
                assertThat(entry.get("shippedAt").asString()).isEqualTo(entry.get("occurredAt").asString());
            }
        }
        assertThat(statuses).containsExactlyInAnyOrder("PENDING", "SHIPPED", "UNVERIFIED", "INVOICE", "AFTERSALE", "RETURNED");
        assertThat(activities.toString()).contains("KP93411", "LOCAL-AFTER", "LOCAL-RETURN")
                .doesNotContain("OTHER-", "KP93412", "测试票一");
        assertThat(data.get("balances").size()).isZero();
        assertThat(viewer.get(path(remote) + "/inventory").statusCode()).isEqualTo(404);
        assertThat(stock(admin, remote).get("activities").toString()).contains("KP93412", "OTHER-RETURN")
                .doesNotContain("LOCAL-", "KP93411");
    }

    @Test
    void deliverySignalsNeverProveTheQuantityAcceptedByTheCustomer() throws Exception {
        var admin = admin();
        var local = warehouse(admin, "客户配送核实仓");
        long id = local.get("id").asLong();
        jdbc.update("""
                INSERT INTO supply_shipment (id, shipment_no, task_id, order_no, warehouse_id, status, shipped_at, deleted)
                VALUES (93801, 'DELIVERY-ACCEPTED', 93800, 'DD253650447837593003', ?, 'ACCEPTED', UTC_TIMESTAMP(6), 0),
                       (93802, 'TRACKING-SIGNED', 93800, 'DD253650447837593003', ?, 'SHIPPED', UTC_TIMESTAMP(6), 0),
                       (93803, 'DELIVERY-EXCEPTION', 93800, 'DD253650447837593003', ?, 'EXCEPTION', UTC_TIMESTAMP(6), 0),
                       (93804, 'STILL-SHIPPED', 93800, 'DD253650447837593003', ?, 'SHIPPED', UTC_TIMESTAMP(6), 0),
                       (93805, 'REMOVED-SHIPMENT', 93800, 'DD253650447837593003', ?, 'ACCEPTED', UTC_TIMESTAMP(6), 1)
                """, id, id, id, id, id);
        jdbc.update("""
                INSERT INTO supply_shipment_item (id, shipment_id, order_item_id, sku_id, shipped_qty, deleted)
                VALUES (93901, 93801, 93013, 8101, 10, 0), (93902, 93802, 93013, 8101, 2, 0),
                       (93903, 93803, 93013, 8101, 3, 0), (93904, 93804, 93013, 8101, 4, 0),
                       (93905, 93805, 93013, 8101, 5, 0), (93906, 93801, 93014, 8102, 6, 1),
                       (93907, 93804, 93014, 8102, 10, 0), (93908, 93804, 93015, 8102, 8, 0)
                """);
        jdbc.update("""
                INSERT INTO supply_delivery_exception
                    (id, shipment_id, order_no, order_item_id, exception_type, affected_qty, status, resolution, deleted)
                VALUES (94101, 93804, 'DD253650447837593003', 93014, 'PARTIAL_REJECT', 2, 'OPEN', NULL, 0),
                       (94102, 93804, 'DD253650447837593003', 93015, 'SHORT_DELIVERY', 1, 'RESOLVED', 'RESHIP', 0),
                       (94103, 93804, 'DD253650447837593003', 93013, 'DAMAGED', 1, 'OPEN', NULL, 1)
                """);
        jdbc.update("""
                INSERT INTO supply_shipment_tracking (id, shipment_id, signed_at, synced_at, deleted)
                VALUES (94001, 93802, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), 0),
                       (94002, 93804, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), 1)
                """);
        var rows = new ArrayList<String>();
        for (var activity : stock(admin, local).get("activities")) {
            rows.add(activity.get("no").asString() + "/" + activity.get("status").asString()
                    + "/" + activity.get("qty").asInt());
        }
        assertThat(rows).containsExactlyInAnyOrder("DELIVERY-ACCEPTED/UNVERIFIED/10", "TRACKING-SIGNED/UNVERIFIED/2",
                "DELIVERY-EXCEPTION/UNVERIFIED/3", "STILL-SHIPPED/SHIPPED/4",
                "STILL-SHIPPED/UNVERIFIED/10", "STILL-SHIPPED/UNVERIFIED/8");
    }

    @Test
    void receivedLotCanTraceItsTransferWithoutOpeningTheSourceWarehouse() throws Exception {
        var admin = admin();
        var source = warehouse(admin, "溯源转出仓");
        var target = warehouse(admin, "溯源转入仓");
        var reader = operator(admin, "lot-reader", target);
        admin.write("POST", path(source) + "/receipts", receive(1), 201);
        var original = stock(admin, source).get("lots").get(0);
        admin.write("POST", path(source) + "/transfers", transfer(target, List.of(lot(original, 4))), 201);
        var order = stock(admin, target).get("transfers").get(0);
        var item = order.get("items").get(0);
        var receipt = Map.of("requestKey", key(), "version", 1,
                "items", List.of(Map.of("itemId", item.get("id").asString(), "qualifiedQty", 4)));
        admin.write("POST", ROOT + "/transfers/" + order.get("id").asString() + "/receipts", receipt, 201);
        var received = stock(reader, target).get("lots").get(0);
        var trace = reader.read(path(target) + "/lots/" + received.get("id").asString() + "/source");
        assertThat(trace.get("transferNo").asString()).isEqualTo(order.get("transferNo").asString());
        assertThat(trace.get("dispatchedAt").asString()).isEqualTo(order.get("dispatchedAt").asString());
        assertThat(trace.get("shippedOn").isNull()).isTrue();
        assertThat(trace.get("sourceLotId").asString()).isEqualTo(original.get("id").asString());
        assertThat(trace.get("address").asString()).isEqualTo("河南省洛阳市洛龙区验证路1号");
        String originalPath = "/lots/" + original.get("id").asString() + "/source";
        assertThat(reader.get(path(source) + originalPath).statusCode()).isEqualTo(404);
        assertThat(reader.get(path(target) + originalPath).statusCode()).isEqualTo(404);
    }

    @Test
    void realRegionsAllowMunicipalitiesDirectCountiesAndTownsWithoutSyntheticAddressParts() throws Exception {
        var admin = admin();
        var regions = admin.read(ROOT + "/regions");
        Map<String, JsonNode> byCode = new HashMap<>();
        for (var row : regions) {
            assertThat(byCode.put(row.get("code").asString(), row)).isNull();
        }
        assertThat(byCode.values().stream().filter(r -> r.get("level").asInt() == 1).count()).isEqualTo(34);
        var parents = new HashSet<String>();
        for (var row : byCode.values()) {
            int level = row.get("level").asInt();
            if (level > 1) {
                String parent = row.get("parentCode").asString();
                assertThat(byCode.get(parent).get("level").asInt()).isEqualTo(level - 1);
                parents.add(parent);
            }
        }
        for (var row : byCode.values()) {
            if (row.get("level").asInt() < 3) {
                assertThat(parents).contains(row.get("code").asString());
            }
        }
        for (var example : List.of(
                List.of("110000", "110100", "110105", "北京市朝阳区"),
                List.of("500000", "500100", "500229", "重庆市城口县"),
                List.of("410000", "419000", "419001", "河南省济源市"),
                List.of("440000", "441900", "441900121", "广东省东莞市虎门镇"),
                List.of("710000", "710100", "710101", "台湾省台北市中正区"),
                List.of("810000", "810100", "810101", "香港特别行政区香港岛中西区"),
                List.of("820000", "820100", "820102", "澳门特别行政区澳门半岛花地玛堂区"))) {
            var form = new HashMap<>(warehouseForm("地址仓" + example.get(2)));
            form.put("provinceCode", example.get(0));
            form.put("cityCode", example.get(1));
            form.put("districtCode", example.get(2));
            form.put("coverageCodes", List.of(example.get(1)));
            admin.write("POST", ROOT, form, 201);
            assertThat(admin.read("supply/warehouse-options?purpose=SUBMIT").toString())
                    .contains(example.get(3) + "验证路1号");
        }
    }

    @Test
    void existingJiyuanAddressAndCoverageCanBeReadAndSavedWithThreeLevels() throws Exception {
        var admin = admin();
        var w = warehouse(admin, "济源旧仓");
        long id = w.get("id").asLong();
        jdbc.update("UPDATE supply_warehouse SET city_code = '419001', district_code = NULL WHERE id = ?", id);
        jdbc.update("DELETE FROM supply_warehouse_coverage WHERE warehouse_id = ?", id);
        jdbc.update("""
                INSERT INTO supply_warehouse_coverage (id, warehouse_id, region_code) VALUES (9501, ?, '419001')
                """, id);

        var row = admin.read(ROOT + "?keyword=济源旧仓&cityCode=419000").at("/items/0");
        assertThat(row.path("id").asString()).isEqualTo(w.get("id").asString());
        assertThat(row.get("cityCode").asString()).isEqualTo("419000");
        assertThat(row.get("districtCode").asString()).isEqualTo("419001");
        assertThat(row.get("coverageCodes").toString()).isEqualTo("[\"419000\"]");
        var edit = new HashMap<>(warehouseForm("济源旧仓"));
        edit.put("version", row.get("version"));
        edit.put("cityCode", row.get("cityCode"));
        edit.put("districtCode", row.get("districtCode"));
        edit.put("coverageCodes", row.get("coverageCodes"));
        admin.write("PUT", path(w), edit, 204);
        assertThat(admin.read("supply/warehouse-options?purpose=SUBMIT").toString()).contains("河南省济源市验证路1号");
    }

    @Test
    void coverageVersionMenuAndScopeStayConsistent() throws Exception {
        var user = new Browser();
        assertThat(user.get(ROOT).statusCode()).isEqualTo(401);
        var admin = admin();
        var a = warehouse(admin, "覆盖甲仓");
        var b = warehouse(admin, "覆盖乙仓");
        assertThat(a.get("id").asString()).isNotEqualTo(a.get("iamUnitId").asString());
        // 整省包含洛阳市，跨省的武汉市仍应独立保留。
        assertThat(a.get("coverageCodes").toString()).isEqualTo("[\"410000\",\"420100\"]");
        assertThat(admin.get(ROOT + "/export?keyword=覆盖甲仓").body())
                .contains("河南省", "洛阳市", "洛龙区", "河南省、武汉市");
        assertThat(admin.get(ROOT + "?size=101").statusCode()).isEqualTo(400);
        admin.write("POST", "system/accounts", account("store-user", unit(a), "WAREHOUSE"), 201);
        user.login("store-user", EMPLOYEE_PASSWORD, 200);
        assertThat(user.read(ROOT + "?keyword=覆盖").get("total").asLong()).isEqualTo(1);
        assertThat(user.read(ROOT + "/summary").get("total").asLong()).isEqualTo(1);
        assertThat(user.get(ROOT + "/by-unit/" + unit(b)).statusCode()).isEqualTo(404);
        assertThat(user.get(path(b) + "/inventory").statusCode()).isEqualTo(404);
        assertThat(user.get(ROOT + "/export").statusCode()).isEqualTo(403);
        user.write("POST", path(a) + "/receipts", receive(1), 403);

        var edit = new HashMap<>(warehouseForm("覆盖新名称"));
        edit.put("version", 1);
        edit.put("provinceCode", "420000");
        admin.write("PUT", path(a), edit, 400);
        edit.put("provinceCode", "410000");
        edit.put("districtCode", "410102");
        admin.write("PUT", path(a), edit, 400);
        assertThat(user.read("auth/me").toString()).contains("覆盖甲仓").doesNotContain("覆盖新名称");
        edit.put("cityCode", "410100");
        edit.put("coverageCodes", List.of());
        admin.write("PUT", path(a), edit, 400);
        edit.put("coverageMode", "ALL");
        edit.put("full", true);
        admin.write("PUT", path(a), edit, 204);
        admin.write("PUT", path(a), edit, 409);
        var detail = user.read(ROOT + "/by-unit/" + unit(a));
        assertThat(detail.get("coverageCodes").isEmpty()).isTrue();
        assertThat(detail.get("full").asBoolean()).isTrue();
        assertThat(admin.get(ROOT + "/export?full=true").body())
                .contains("覆盖新名称", "郑州市", "中原区", "全国").doesNotContain("覆盖乙仓");
        edit.put("version", 2);
        edit.put("status", "DISABLED");
        admin.write("PUT", path(a), edit, 204);
        assertThat(user.read("auth/me").toString()).doesNotContain("覆盖新名称");
        assertThat(user.get(path(a) + "/inventory").statusCode()).isEqualTo(404);
        admin.write("POST", path(a) + "/receipts", receive(1), 404);
    }

    @Test
    void receiptTemplateKeepsSkuCodesAsText() throws Exception {
        var admin = admin();
        var target = warehouse(admin, "模板测试仓");
        var file = admin.download(path(target) + "/receipts/template");
        assertThat(file.statusCode()).isEqualTo(200);
        try (var workbook = WorkbookFactory.create(new ByteArrayInputStream(file.body()))) {
            var sheet = workbook.getSheetAt(0);
            assertThat(sheet.getColumnStyle(0).getDataFormatString()).isEqualTo("@");
            assertThat(sheet.getRow(0).getCell(0).getStringCellValue()).isEqualTo("SKU编码");
        }
    }

    @Test
    void ledgerExportDoesNotSkipTiedTimesOrStopAtAnEmptyFilteredBatch() throws Exception {
        var admin = admin();
        var local = warehouse(admin, "流水分页仓");
        jdbc.update("""
                INSERT INTO supply_inventory_ledger
                    (id, warehouse_id, sku_id, biz_type, biz_no, delta_available, after_available, occurred_at)
                WITH RECURSIVE seq(n) AS (
                    SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < 501
                )
                SELECT 9000000000 + n, ?, 8101, 'MANUAL_IN', CONCAT('PAGE-', n, '-END'), 1, n,
                       '2026-12-16 16:00:00.123456'
                FROM seq
                """, local.get("id").asLong());
        String url = path(local) + "/ledger/export?skuId=8101&from=2026-12-17&to=2026-12-17";
        var all = admin.get(url);
        assertThat(all.statusCode()).isEqualTo(200);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM iam_audit WHERE action_name = '导出库存流水' AND target = ?
                """, Integer.class, local.get("id").asString())).isOne();
        var rows = all.body().lines().skip(1).toList();
        assertThat(rows).hasSize(501);
        for (int index = 0; index < rows.size(); index++) {
            assertThat(rows.get(index)).contains("\"PAGE-" + (501 - index) + "-END\"");
        }
        var last = admin.get(url + "&keyword=PAGE-1-END");
        assertThat(last.statusCode()).isEqualTo(200);
        assertThat(last.body().lines().count()).isEqualTo(2);
        assertThat(last.body()).contains("\"PAGE-1-END\"");
    }

    @Test
    void ledgerExportMatchesShanghaiDaysAndVisibleSkuFields() throws Exception {
        var admin = admin();
        var local = warehouse(admin, "流水查询仓");
        var input = new HashMap<>(receive(1));
        input.put("reason", "=1+1");
        admin.write("POST", path(local) + "/receipts", input, 201);
        jdbc.update("""
                UPDATE supply_inventory_ledger SET occurred_at = '2026-12-16 16:00:00'
                WHERE warehouse_id = ?
                """, local.get("id").asLong());
        String url = path(local) + "/ledger/export?";
        var day = admin.get(url + "from=2026-12-17&to=2026-12-17&category=CHECK&skuId=8101&keyword=check-goods");
        assertThat(day.statusCode()).isEqualTo(200);
        assertThat(day.body()).contains("手工入库", "CHECK-A", "2026-12-17 00:00:00", "'=1+1");
        assertThat(day.body().lines().count()).isEqualTo(2);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM iam_audit WHERE action_name = '导出库存流水' AND target = ?
                """, Integer.class, local.get("id").asString())).isOne();
        for (String condition : List.of("to=2026-12-16", "from=2026-12-18", "category=验证品类", "supplier=OTHER",
                "skuId=8102", "keyword=CHECK-B", "transitOnly=true", "operatorName=OTHER")) {
            var empty = admin.get(url + condition);
            assertThat(empty.statusCode()).as(condition).isEqualTo(200);
            assertThat(empty.body().lines().count()).as(condition).isOne();
        }
        assertThat(admin.get(url + "from=2026-12-17&to=2026-12-16").statusCode()).isEqualTo(400);

        var lot = stock(admin, local).at("/lots/0");
        admin.write("POST", path(local) + "/adjustments", Map.of(
                "requestKey", key(), "lotId", lot.get("id").asString(), "version", lot.get("version").asLong(),
                "deltaQty", -8, "reason", "-8"), 201);
        var adjustment = admin.get(url + "bizType=ADJUST");
        assertThat(adjustment.statusCode()).isEqualTo(200);
        assertThat(adjustment.body()).contains("\"-8\",\"0\",\"0\",\"4\"", "\"'-8\"");
    }

    @Test
    void atomicDispatchAndPartialReceiptsKeepLotAndBalanceInSync() throws Exception {
        var admin = admin();
        var a = warehouse(admin, "转出仓");
        var b = warehouse(admin, "签收仓");
        var input = receive(1);
        admin.write("POST", path(a) + "/receipts", input, 201);
        admin.write("POST", path(a) + "/receipts", input, 409);
        admin.write("POST", path(a) + "/receipts", receive(1), 201);
        admin.write("POST", path(a) + "/receipts", receive(Integer.MAX_VALUE), 400);
        var lots = stock(admin, a).get("lots");
        assertThat(lots.size()).isEqualTo(2);
        var first = lot(lots.get(0), 10);
        admin.write("POST", path(a) + "/transfers", transfer(a, List.of(first)), 400);
        admin.write("POST", path(a) + "/transfers", transfer(b, List.of(first, lot(lots.get(1), 13))), 409);
        assertThat(stock(admin, a).get("balances").get(0).get("availableQty").asInt()).isEqualTo(24);
        assertThat(stock(admin, b).get("balances").isEmpty()).isTrue();
        var dispatch = transfer(b, List.of(first));
        admin.write("POST", path(a) + "/transfers", dispatch, 201);
        admin.write("POST", path(a) + "/transfers", dispatch, 409);
        var origin = stock(admin, a);
        assertThat(origin.get("lots").get(0).get("remainingQty").asInt()).isEqualTo(2);
        assertThat(origin.get("lots").get(1).get("remainingQty").asInt()).isEqualTo(12);
        var target = stock(admin, b);
        var order = target.get("transfers").get(0);
        String base = ROOT + "/transfers/" + order.get("id").asString();
        String sign = base + "/receipts";
        String item = order.get("items").get(0).get("id").asString();
        assertThat(admin.get(base + "/export?warehouseId=" + b.get("id").asString()).body())
                .contains("CHECK-A", "TEST-01");
        var unrelated = warehouse(admin, "无关导出仓");
        assertThat(admin.get(base + "/export?warehouseId=" + unrelated.get("id").asString()).statusCode())
                .isEqualTo(404);
        assertThat(admin.get(path(b) + "/export").body()).contains("CHECK-A").doesNotContain("TEST-01");
        assertThat(admin.get(path(b) + "/checklist/export").body()).contains("CHECK-A", "核验人签字");
        var outbound = admin.get(path(a) + "/checklist/export");
        assertThat(outbound.statusCode()).isEqualTo(200);
        assertThat(outbound.body()).contains("核验人签字").doesNotContain("CHECK-A");
        var balance = stock(admin, b).get("balances").get(0);
        assertThat(balance.get("availableQty").asInt()).isZero();
        assertThat(balance.get("inTransitQty").asInt()).isEqualTo(10);

        String withStock = "?warehouseType=REGIONAL&hasStock=true";
        assertThat(admin.get(ROOT + "/export" + withStock).body()).contains("转出仓").doesNotContain("签收仓");
        assertThat(admin.read(ROOT + withStock + "&keyword=签收仓").get("total").asInt()).isZero();
        assertThat(admin.read(ROOT + "?warehouseType=HQ&keyword=转出仓").get("total").asInt()).isZero();
        assertThat(admin.read(ROOT + "?hasStock=false&keyword=签收仓").get("total").asInt()).isOne();
        assertThat(admin.get(ROOT + "?warehouseType=UNKNOWN").statusCode()).isEqualTo(400);

        admin.write("POST", "system/roles", Map.of("code", "CHECK_EXPORT", "name", "本仓核货导出", "enabled", true,
                "grants", List.of(grant("warehouseDetail", "UNIT"), grant("warehouseDetail.export", "UNIT"))), 201);
        admin.write("POST", "system/accounts", account("check-export", unit(b), "CHECK_EXPORT"), 201);
        var exporter = new Browser();
        exporter.login("check-export", EMPLOYEE_PASSWORD, 200);
        assertThat(exporter.get(base + "/export?warehouseId=" + a.get("id").asString()).statusCode()).isEqualTo(404);
        assertThat(exporter.get(path(a) + "/export").statusCode()).isEqualTo(404);
        assertThat(exporter.get(path(a) + "/ledger/export").statusCode()).isEqualTo(404);

        admin.write("POST", "system/roles", Map.of("code", "SIGN_ONLY", "name", "仅签收", "enabled", true,
                "grants", List.of(grant("warehouseDetail", "UNIT"), grant("warehouseDetail.sign", "UNIT"))), 201);
        admin.write("POST", "system/accounts", account("check-sign", unit(b), "SIGN_ONLY"), 201);
        var receiver = new Browser();
        receiver.login("check-sign", EMPLOYEE_PASSWORD, 200);
        assertThat(receiver.get(path(b) + "/checklist/export").statusCode()).isEqualTo(403);
        assertThat(receiver.get(path(b) + "/ledger/export").statusCode()).isEqualTo(403);
        var receipt = Map.of("requestKey", key(), "version", 1, "items", List.of(
                Map.of("itemId", item, "qualifiedQty", 7, "damagedQty", 1, "reason", "外包装破损")));
        receiver.write("POST", sign, receipt, 201);
        receiver.write("POST", sign, receipt, 409);
        // 新版本仍有两件在途，即使本次数量足够也不能复用旧请求号。
        receiver.write("POST", sign, Map.of("requestKey", receipt.get("requestKey"), "version", 2,
                "items", List.of(Map.of("itemId", item, "qualifiedQty", 1))), 409);
        var afterRetry = stock(admin, b);
        assertThat(afterRetry.get("ledger").size()).isEqualTo(2);
        assertThat(afterRetry.get("lots").size()).isOne();
        assertThat(afterRetry.at("/transfers/0/receipts").size()).isOne();
        var partial = afterRetry.get("balances").get(0);
        assertThat(partial.get("availableQty").asInt()).isEqualTo(7);
        assertThat(partial.get("inTransitQty").asInt()).isEqualTo(2);
        assertThat(exporter.get(path(b) + "/checklist/export").body())
                .contains("\"10\",\"2\",\"7\",\"1\",\"0\",\"0\"");
        var shortage = Map.of("requestKey", key(), "version", 2, "items", List.of(
                Map.of("itemId", item, "shortQty", 2, "reason", "已核对短少")));
        receiver.write("POST", sign, shortage, 403);
        admin.write("POST", sign, Map.of("requestKey", key(), "version", 2,
                "items", List.of(Map.of("itemId", item, "shortQty", 2))), 400);
        admin.write("POST", sign, shortage, 201);
        var closed = stock(admin, b);
        assertThat(closed.get("balances").get(0).get("inTransitQty").asInt()).isZero();
        assertThat(closed.get("lots").get(0).get("remainingQty").asInt()).isEqualTo(7);
        assertThat(closed.get("transfers").get(0).get("status").asString()).isEqualTo("RECEIVED");
        assertThat(closed.at("/transfers/0/receipts/0/items/0/reason").asString()).isEqualTo("已核对短少");
        assertThat(closed.at("/transfers/0/receipts/1/items/0/reason").asString()).isEqualTo("外包装破损");
        assertThat(closed.get("ledger").size()).isEqualTo(3);
        String ledger = path(b) + "/ledger/export?transitOnly=true&bizType=TRANSFER_IN";
        var differences = exporter.get(ledger);
        assertThat(differences.statusCode()).isEqualTo(200);
        assertThat(differences.body()).contains("调拨差异", "调拨入库含差异", "外包装破损", "已核对短少")
                .contains("\"7\",\"0\",\"-8\"", "\"0\",\"0\",\"-2\"")
                .doesNotContain("调拨在途");
        String lotId = closed.at("/lots/0/id").asString();
        assertThat(exporter.get(ledger + "&lotId=" + lotId + "&operatorName=check-sign").body())
                .contains("调拨入库含差异").doesNotContain("调拨差异");
        var finished = admin.get(path(b) + "/checklist/export");
        assertThat(finished.statusCode()).isEqualTo(200);
        assertThat(finished.body()).contains("核验人签字").doesNotContain("CHECK-A");
        assertThat(admin.get(base + "/export?warehouseId=" + a.get("id").asString()).body())
                .contains("CHECK-A", "TEST-01");
    }

    @Test
    void simultaneousTransfersCannotOversellAndAdjustmentCannotConsumeReservations() throws Exception {
        var admin = admin();
        var a = warehouse(admin, "来源批次仓");
        var b = warehouse(admin, "并发收货仓");
        admin.write("POST", path(a) + "/receipts", receive(1), 201);
        var source = stock(admin, a).get("lots").get(0);
        var line = lot(source, 8);
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<Integer> action = () -> {
                start.await();
                return admin.send(path(a) + "/transfers", "POST", transfer(b, List.of(line))).statusCode();
            };
            var x = pool.submit(action);
            var y = pool.submit(action);
            start.countDown();
            assertThat(List.of(x.get(), y.get())).containsExactlyInAnyOrder(201, 409);
        }
        jdbc.update("UPDATE supply_warehouse_inventory SET reserved_qty = 3, available_qty = 1 WHERE warehouse_id = ?",
                a.get("id").asString());
        var adjustment = new HashMap<String, Object>();
        adjustment.put("lotId", source.get("id").asString());
        adjustment.put("version", 2);
        adjustment.put("requestKey", key());
        adjustment.put("reason", "复盘差异");
        adjustment.put("deltaQty", -2);
        admin.write("POST", path(a) + "/adjustments", adjustment, 409);
        adjustment.put("deltaQty", -1);
        admin.write("POST", path(a) + "/adjustments", adjustment, 201);
        var after = stock(admin, a);
        assertThat(after.get("balances").get(0).get("reservedQty").asInt()).isEqualTo(3);
        assertThat(after.get("lots").get(0).get("remainingQty").asInt()).isEqualTo(3);
        assertThat(after.get("ledger").get(0).get("reason").asString()).isEqualTo("复盘差异");
    }
}
