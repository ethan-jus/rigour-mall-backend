package com.rigour.mall.web.admin.supply;

import com.rigour.mall.supply.api.Inventory.Entry;
import com.rigour.mall.supply.api.Inventory.LedgerFilter;
import com.rigour.mall.web.admin.CsvExport;
import com.rigour.mall.web.admin.supply.InventoryController.EntryView;
import com.rigour.mall.web.admin.supply.SupplyController.Product;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.stream.Stream;

record InventoryLedgerExport(
        @Schema(description = "按商品、规格、品类、业务单号、批次或经办人模糊匹配") String keyword,
        @Schema(type = "string") Long skuId, @Schema(type = "string") Long lotId,
        @Schema(description = "品类编码，历史无编码时按名称") String category,
        @Schema(description = "默认供应商编码，无编码时按名称") String supplier,
        String bizType, String operatorName, LocalDate from, LocalDate to,
        @Schema(description = "仅导出在途件数有变化的流水") Boolean transitOnly) {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    @Schema(hidden = true)
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZONE);

    LedgerFilter query() {
        return new LedgerFilter(skuId, lotId, bizType, Boolean.TRUE.equals(transitOnly),
                from == null ? null : from.atStartOfDay(ZONE).toInstant(),
                to == null ? null : to.plusDays(1).atStartOfDay(ZONE).toInstant());
    }

    // 后续批次可能因仓库停用或查询失败而中止，全部完成前不能向客户端发送文件。
    void download(HttpServletResponse response, Consumer<CsvExport> writeRows) throws IOException {
        var file = Files.createTempFile("inventory-ledger-", ".csv");
        try {
            var writer = new PrintWriter(Files.newBufferedWriter(file));
            try (writer) {
                writeRows.accept(new CsvExport(writer, "发生时间", "业务类型", "业务单号", "入库批次",
                        "商品编码", "商品", "规格编码", "规格", "品类", "默认供应商", "可用变动", "占用变动", "在途变动",
                        "变动后可用", "变动后占用", "变动后在途", "经办人", "原因"));
            }
            if (writer.checkError()) {
                throw new IOException("库存流水文件写入失败");
            }
            response.setContentType("text/csv;charset=UTF-8");
            response.setHeader("Content-Disposition", "attachment; filename=inventory-ledger.csv");
            // 由容器在请求结束时完成响应，避免客户端按预设长度提前结束下载，此时导出审计可能还未写入。
            Files.copy(file, response.getOutputStream());
        } finally {
            Files.deleteIfExists(file);
        }
    }

    void write(CsvExport csv, List<EntryView> entries, Map<String, Product> products) {
        String term = Objects.toString(keyword, "").toLowerCase(Locale.ROOT);
        for (var row : entries) {
            Entry e = row.entry();
            Product p = products.get(e.skuId());
            if (!matches(e, row.operatorName(), p, term)) {
                continue;
            }
            csv.rowWithIntegers(TIME.format(e.occurredAt()), label(e), e.bizNo(), e.lotId(),
                    p == null ? null : p.productCode(), p == null ? null : p.productName(),
                    p == null ? e.skuId() : p.skuCode(), p == null ? null : p.specSummary(),
                    p == null ? null : p.categoryName(), p == null ? null : p.supplierName(),
                    e.deltaAvailable(), e.deltaReserved(), e.deltaInTransit(),
                    e.afterAvailable(), e.afterReserved(), e.afterInTransit(),
                    row.operatorName(), e.reason());
        }
    }

    private boolean matches(Entry e, String operator, Product p, String term) {
        if (!exact(bizType, e.bizType()) || !exact(operatorName, operator)
                || !exact(category, p == null ? null : codeOrName(p.categoryCode(), p.categoryName()))
                || !exact(supplier, p == null ? null : codeOrName(p.supplierCode(), p.supplierName()))) {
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
            case "EXCHANGE_RESERVE" -> "换货预占";
            case "EXCHANGE_DEDUCT" -> "换货补发出库";
            default -> e.bizType();
        };
    }
}
