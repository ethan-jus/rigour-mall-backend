package com.rigour.mall.web.admin.supply;

import com.rigour.mall.supply.api.Inventory.Entry;
import com.rigour.mall.web.admin.CsvExport;
import com.rigour.mall.web.admin.supply.InventoryController.EntryView;
import com.rigour.mall.web.admin.supply.SupplyController.Product;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

record InventoryLedgerExport(
        @Schema(description = "按商品、规格、品类、业务单号、批次或经办人模糊匹配") String keyword,
        String skuId, String lotId,
        @Schema(description = "品类编码，历史无编码时按名称") String category,
        @Schema(description = "默认供应商编码，无编码时按名称") String supplier,
        String bizType, String operatorName, LocalDate from, LocalDate to,
        @Schema(description = "仅导出在途件数有变化的流水") Boolean transitOnly) {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZONE);

    void write(HttpServletResponse response, List<EntryView> entries, Map<String, Product> products) throws IOException {
        var csv = new CsvExport(response, "inventory-ledger.csv", "发生时间", "业务类型", "业务单号", "入库批次",
                "商品编码", "商品", "规格编码", "规格", "品类", "默认供应商", "可用变动", "占用变动", "在途变动",
                "变动后可用", "变动后占用", "变动后在途", "经办人", "原因");
        String term = Objects.toString(keyword, "").toLowerCase(Locale.ROOT);
        for (var row : entries) {
            Entry e = row.entry();
            Product p = products.get(e.skuId());
            if (!matches(e, row.operatorName(), p, term)) {
                continue;
            }
            csv.row(TIME.format(e.occurredAt()), label(e), e.bizNo(), e.lotId(),
                    p == null ? null : p.productCode(), p == null ? null : p.productName(),
                    p == null ? e.skuId() : p.skuCode(), p == null ? null : p.specSummary(),
                    p == null ? null : p.categoryName(), p == null ? null : p.supplierName(),
                    Integer.toString(e.deltaAvailable()), Integer.toString(e.deltaReserved()),
                    Integer.toString(e.deltaInTransit()), Integer.toString(e.afterAvailable()),
                    Objects.toString(e.afterReserved(), ""), Objects.toString(e.afterInTransit(), ""),
                    row.operatorName(), e.reason());
        }
    }

    private boolean matches(Entry e, String operator, Product p, String term) {
        if (!exact(skuId, e.skuId()) || !exact(lotId, e.lotId()) || !exact(bizType, e.bizType())
                || !exact(operatorName, operator) || Boolean.TRUE.equals(transitOnly) && e.deltaInTransit() == 0
                || !exact(category, p == null ? null : codeOrName(p.categoryCode(), p.categoryName()))
                || !exact(supplier, p == null ? null : codeOrName(p.supplierCode(), p.supplierName()))) {
            return false;
        }
        var day = e.occurredAt().atZone(ZONE).toLocalDate();
        if (from != null && day.isBefore(from) || to != null && day.isAfter(to)) {
            return false;
        }
        if (term.isEmpty()) {
            return true;
        }
        var fields = Stream.of(e.bizNo(), e.lotId(), operator);
        if (p != null) {
            fields = Stream.concat(fields, Stream.of(p.productName(), p.productCode(), p.skuCode(),
                    p.specSummary(), p.categoryName()));
        }
        return fields.filter(Objects::nonNull).anyMatch(s -> s.toLowerCase(Locale.ROOT).contains(term));
    }

    private static boolean exact(String filter, String value) {
        return filter == null || filter.isEmpty() || filter.equals(value);
    }

    private static String codeOrName(String code, String name) {
        return code == null || code.isBlank() ? name : code;
    }

    private static String label(Entry e) {
        if ("TRANSFER_IN".equals(e.bizType()) && -e.deltaInTransit() > e.deltaAvailable()) {
            return e.deltaAvailable() == 0 ? "调拨差异" : "调拨入库含差异";
        }
        return switch (e.bizType()) {
            case "PURCHASE_SHIP" -> "备货发货";
            case "PURCHASE_IN" -> "备货验收";
            case "MANUAL_IN" -> "手工入库";
            case "ADJUST" -> "库存更正";
            case "TRANSFER_OUT" -> "调拨转出";
            case "TRANSFER_IN" -> "调拨入库";
            case "TRANSFER_TRANSIT" -> "调拨在途";
            case "ORDER_RESERVE" -> "订单占用";
            case "ORDER_DEDUCT" -> "订单出库";
            case "ORDER_RELEASE" -> "释放占用";
            case "AFTERSALE_IN" -> "售后入库";
            default -> e.bizType();
        };
    }
}
