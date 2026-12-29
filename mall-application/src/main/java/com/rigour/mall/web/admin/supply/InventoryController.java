package com.rigour.mall.web.admin.supply;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.rigour.mall.catalog.api.SkuDirectory.Sku;
import com.rigour.mall.catalog.api.SkuDirectory;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.supply.api.Inventory.Inspection;
import com.rigour.mall.supply.api.Inventory.Operator;
import com.rigour.mall.supply.api.Inventory;
import com.rigour.mall.supply.api.WarehouseDirectory;
import com.rigour.mall.usecase.supply.SupplyAccess;
import com.rigour.mall.usecase.supply.WarehouseActivity;
import tools.jackson.databind.ObjectMapper;
import com.rigour.mall.web.admin.CsvExport;
import com.rigour.mall.web.admin.supply.SupplyController.Product;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "分仓库存与调拨")
@RestController
@RequestMapping("/api/admin/v1/supply/warehouses")
@ApiResponse(responseCode = "404", description = "仓库或单据不可用")
@ApiResponse(responseCode = "409", description = "已办理、过期或库存不足")
class InventoryController {
    private static final int LEDGER_BATCH_SIZE = 500;
    private static final String KEY = "[a-zA-Z0-9._:-]{1,64}";

    record EntryView(@JsonUnwrapped Inventory.Entry entry, String operatorName) {}
    record SourceView(@JsonUnwrapped Inventory.Source source, String operatorName, List<String> photoKeys) {}
    record InventoryView(List<Inventory.Balance> balances, List<Inventory.Lot> lots,
                         List<Inventory.Transfer> transfers, List<EntryView> ledger,
                         List<Product> skus, List<WarehouseActivity.Row> activities,
                         @Schema(description = "本仓未验完的采购发货行。skuId 为规格，planNo 为计划号，deliveryNo 为发货批次，"
                                 + "carrierName 为承运商，trackingNo 为运单号，shippedOn 为发货日期。"
                                 + "在途件数为 shippedQty 发货件数减 inspectedQty 已验件数（含拒收）。")
                         List<Inventory.PurchaseTransit> purchaseTransit) {}
    record Input(@NotNull @Schema(type = "string") @Min(1) Long skuId,
                 @NotBlank @Pattern(regexp = "PIECE|BOX") String inputUnit,
                 @NotNull @Min(1) Integer inputQty, @Min(1) Integer packQty) {}
    record Receive(@NotBlank @Pattern(regexp = KEY) String requestKey,
                   @NotNull @Size(min = 1, max = 500) List<@NotNull @Valid Input> items,
                   @Size(max = 500) String reason) {}
    record Adjustment(@NotBlank @Pattern(regexp = KEY) String requestKey,
                      @NotNull @Schema(type = "string") @Min(1) Long lotId,
                      @NotNull @Min(1) Long version, @NotNull Integer deltaQty,
                      @NotBlank @Size(max = 500) String reason) {}
    record DispatchLine(@NotNull @Schema(type = "string") @Min(1) Long lotId,
                        @NotNull @Min(1) Long version, @NotNull @Min(1) Integer qty) {}
    @Schema(name = "TransferRequest", description = "批次转出，以件计量")
    record Transfer(@NotBlank @Pattern(regexp = KEY) String requestKey,
                    @NotNull @Schema(type = "string") @Min(1) Long targetWarehouseId,
                    @NotBlank @Size(max = 80) String carrierName, @NotBlank @Size(max = 64) String trackingNo,
                    @Schema(description = "顺丰、中通面单电话尾号，选填，省略时使用默认联系电话", example = "0123")
                    @Pattern(regexp = "[0-9]{4}") String phoneTail,
                    @Size(max = 10) List<@NotBlank String> photoKeys,
                    @NotNull @Size(min = 1, max = 100) List<@NotNull @Valid DispatchLine> items) {}
    @Schema(description = "签收行未填写的数量按 0 处理，合计必须大于 0")
    record InspectionLine(@NotBlank String itemId, @Min(0) Integer qualifiedQty, @Min(0) Integer damagedQty,
                          @Min(0) Integer rejectedQty, @Min(0) Integer shortQty, @Size(max = 500) String reason) {
        InspectionLine {
            qualifiedQty = Objects.requireNonNullElse(qualifiedQty, 0);
            damagedQty = Objects.requireNonNullElse(damagedQty, 0);
            rejectedQty = Objects.requireNonNullElse(rejectedQty, 0);
            shortQty = Objects.requireNonNullElse(shortQty, 0);
        }
    }
    @Schema(description = "仅填本次数量，未到货保留在途。短少由额外授权人员确认。")
    record Sign(@NotBlank @Pattern(regexp = KEY) String requestKey, @NotNull @Min(1) Long version,
                @Size(max = 10) List<@NotBlank String> photoKeys,
                @NotNull @Size(min = 1, max = 100) List<@NotNull @Valid InspectionLine> items) {}

    private final Inventory inventory;
    private final SkuDirectory skus;
    private final StaffPlatform staff;

    private final WarehouseDirectory warehouses;
    private final WarehouseActivity activity;
    private final InventoryProducts products;
    private final ObjectMapper json;

    InventoryController(Inventory inventory, SkuDirectory skus, StaffPlatform staff,
                        WarehouseActivity activity, InventoryProducts products, ObjectMapper json,
                        WarehouseDirectory warehouses) {
        this.warehouses = warehouses;
        this.activity = activity;
        this.products = products;
        this.json = json;
        this.inventory = inventory;
        this.skus = skus;
        this.staff = staff;
    }

    private Operator operator(Actor actor, String key, String code) {
        return new Operator(actor.access().id(), SupplyAccess.units(actor, "warehouseDetail", code), key);
    }

    private Map<String, String> audit(Actor actor, String action, String no) {
        staff.record(actor, "仓库管理", action, no, true);
        return Map.of("no", no);
    }

    @Operation(summary = "查询单仓余额、批次、流水、调拨和仓储活动",
            description = "采购发货、验收流水按本仓实际明细返回 sourcePlanNo，来源无法核实时为空。"
                    + "purchaseTransit 仅包含本仓未验完的采购发货行。"
                    + "PENDING 按本仓未完成履约行返回 taskLine，历史无明细时为空。"
                    + "配送 qty 为实发件数，退货处理中为申请件数，退货完成为仓收件数。发票仅返回申请信息。")
    @ApiResponse(responseCode = "200", description = "查询成功", useReturnTypeSchema = true)
    @GetMapping("/{id}/inventory")
    @PreAuthorize("hasAuthority('warehouseDetail')")
    // 库存余额与配送活动必须来自同一快照，否则并发出库会让同一件同时计入预占和实发。
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    InventoryView stock(@RequestAttribute Actor actor, @PathVariable long id) {
        var units = SupplyAccess.units(actor, "warehouseDetail");
        var stock = inventory.snapshot(units, id);
        var rows = activity.list(actor, units, id);
        var keys = java.util.stream.Stream.of(
                        stock.balances().stream().map(Inventory.Balance::skuId),
                        stock.lots().stream().map(Inventory.Lot::skuId),
                        stock.ledger().stream().map(Inventory.Entry::skuId),
                        stock.transfers().stream().flatMap(t -> t.items().stream()).map(Inventory.Line::skuId),
                        rows.stream().map(WarehouseActivity.Row::skuId))
                .flatMap(Function.identity())
                .filter(Objects::nonNull)
                .distinct()
                .map(Long::valueOf)
                .toList();
        return new InventoryView(stock.balances(), stock.lots(), stock.transfers(), entries(stock.ledger()),
                products.describe(skus.inventory(keys)), rows, stock.purchaseTransit());
    }

    private List<EntryView> entries(List<Inventory.Entry> ledger) {
        var operators = ledger.stream()
                .map(Inventory.Entry::operatorId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        var names = staff.displayNames(operators);
        return ledger.stream()
                .map(e -> new EntryView(e, e.operatorId() == null ? null : names.get(e.operatorId())))
                .toList();
    }

    @Operation(summary = "查询本仓指定批次的来源与物流")
    @GetMapping("/{id}/lots/{lotId}/source")
    @PreAuthorize("hasAuthority('warehouseDetail')")
    SourceView source(@RequestAttribute Actor actor, @PathVariable long id, @PathVariable long lotId) {
        var source = inventory.source(SupplyAccess.units(actor, "warehouseDetail"), id, lotId);
        String name = staff.displayNames(Set.of(source.operatorId())).get(source.operatorId());
        boolean transfer = "TRANSFER_IN".equals(source.sourceType());
        // 采购发货凭证只对同仓有采购或到货权限的人显示，不能借商品追溯扩大范围。
        var photos = source.photoJson() == null || !transfer && !canViewDelivery(actor, id)
                ? List.<String>of() : List.of(json.readValue(source.photoJson(), String[].class));
        return new SourceView(source, name, photos);
    }

    private boolean canViewDelivery(Actor actor, long id) {
        var allowed = new java.util.HashSet<>(SupplyAccess.optionalUnits(actor, "arrivals"));
        allowed.addAll(SupplyAccess.optionalUnits(actor, "stockPlans", "stockPlans.purchase"));
        var warehouse = warehouses.get(SupplyAccess.units(actor, "warehouseDetail"), id);
        return allowed.contains(Long.parseLong(warehouse.iamUnitId()));
    }

    private Map<String, Product> exportProducts(List<Long> keys) {
        return skus.inventory(keys).stream()
                .map(Product::new)
                .collect(Collectors.toMap(Product::id, Function.identity()));
    }

    @Operation(summary = "按件或箱批量入库，整批原子提交")
    @PostMapping("/{id}/receipts")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('warehouseDetail.receive')")
    @Transactional
    Map<String, String> receive(@RequestAttribute Actor actor, @PathVariable long id,
                                @Valid @RequestBody Receive body) {
        var op = operator(actor, body.requestKey(), "warehouseDetail.receive");
        var products = skus.active(body.items().stream().map(Input::skuId).toList()).stream()
                .collect(Collectors.toMap(Sku::id, Function.identity()));
        var items = body.items().stream().map(input -> {
            var sku = products.get(input.skuId());
            if (sku == null) {
                throw BizException.badRequest("入库规格不存在或不可用");
            }
            if (input.packQty() != null && input.packQty() != sku.packQty()) {
                throw BizException.stateConflict("商品箱规已变更，请核对后重试");
            }
            return new Inventory.Input(sku.id(), input.inputUnit(), input.inputQty(), sku.packQty());
        }).toList();
        return audit(actor, "手工入库", inventory.receive(op, id, items, body.reason()));
    }

    @Operation(summary = "按来源批次登记带原因的库存更正")
    @PostMapping("/{id}/adjustments")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('warehouseDetail.adjust')")
    @Transactional
    Map<String, String> adjust(@RequestAttribute Actor actor, @PathVariable long id,
                               @Valid @RequestBody Adjustment body) {
        var op = operator(actor, body.requestKey(), "warehouseDetail.adjust");
        String no = inventory.adjust(op, id, body.lotId(), body.version(), body.deltaQty(), body.reason());
        return audit(actor, "库存更正", no);
    }

    @Operation(summary = "按库存批次转出并记目标仓在途")
    @PostMapping("/{id}/transfers")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('warehouseDetail.transfer')")
    @Transactional
    Map<String, String> transfer(@RequestAttribute Actor actor, @PathVariable long id,
                                 @Valid @RequestBody Transfer body) {
        var op = operator(actor, body.requestKey(), "warehouseDetail.transfer");
        var items = body.items().stream()
                .map(i -> new Inventory.Dispatch(i.lotId(), i.version(), i.qty()))
                .toList();
        var shipment = new Inventory.Shipment(body.targetWarehouseId(), body.carrierName().strip(),
                body.trackingNo().strip(), body.phoneTail(), Objects.requireNonNullElse(body.photoKeys(), List.of()), items);
        return audit(actor, "跨仓转出", inventory.dispatch(op, id, shipment));
    }

    @Operation(summary = "按调拨行签收或独立确认短少")
    @PostMapping("/transfers/{id}/receipts")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyAuthority('warehouseDetail.sign','warehouseDetail.shortage')")
    @Transactional
    Map<String, String> sign(@RequestAttribute Actor actor, @PathVariable long id, @Valid @RequestBody Sign body) {
        // 同一请求混合签收与短少时，必须同时具有两项操作对目标仓的授权。
        var permissions = new ArrayList<>(List.of("warehouseDetail"));
        if (body.items().stream().anyMatch(i -> i.shortQty() > 0)) {
            permissions.add("warehouseDetail.shortage");
        }
        if (body.items().stream().anyMatch(i -> i.qualifiedQty() > 0 || i.damagedQty() > 0 || i.rejectedQty() > 0)) {
            permissions.add("warehouseDetail.sign");
        }
        var units = SupplyAccess.units(actor, permissions.toArray(String[]::new));
        var op = new Operator(actor.access().id(), units, body.requestKey());
        var rows = body.items().stream()
                .map(i -> new Inspection(null, i.itemId(), i.qualifiedQty(), i.damagedQty(),
                        i.rejectedQty(), i.shortQty(), i.reason()))
                .toList();
        String no = inventory.inspect(op, id, body.version(), rows,
                Objects.requireNonNullElse(body.photoKeys(), List.of()));
        return audit(actor, permissions.contains("warehouseDetail.shortage") ? "调拨短少确认" : "调拨签收", no);
    }

    @Operation(summary = "导出授权仓库存余额")
    @ApiResponse(responseCode = "200", description = "CSV 文件",
            content = @Content(mediaType = "text/csv", schema = @Schema(type = "string", format = "binary")))
    @GetMapping(value = "/{id}/export", produces = "text/csv")
    @PreAuthorize("hasAuthority('warehouseDetail.export')")
    void export(@RequestAttribute Actor actor, @PathVariable long id, HttpServletResponse response) throws IOException {
        var units = SupplyAccess.units(actor, "warehouseDetail", "warehouseDetail.export");
        var balances = inventory.balances(units, id);
        var products = exportProducts(balances.stream().map(b -> Long.valueOf(b.skuId())).toList());
        var csv = new CsvExport(response, "inventory.csv", "规格编码", "商品", "规格", "可用", "占用", "实物", "在途");
        for (var b : balances) {
            Product p = products.get(b.skuId());
            csv.row(p == null ? b.skuId() : p.skuCode(),
                    p == null ? "" : p.productName(), p == null ? "" : p.specSummary(),
                    Integer.toString(b.availableQty()), Integer.toString(b.reservedQty()),
                    Long.toString((long) b.availableQty() + b.reservedQty()), Integer.toString(b.inTransitQty()));
        }
        staff.record(actor, "仓库管理", "导出库存", Long.toString(id), !response.getWriter().checkError());
    }

    @Operation(summary = "按筛选条件导出授权仓库存流水",
            description = "日期按北京时间含起止日，调拨差异与含差异入库均按 TRANSFER_IN 筛选。")
    @ApiResponse(responseCode = "200", description = "库存流水 CSV",
            content = @Content(mediaType = "text/csv", schema = @Schema(type = "string", format = "binary")))
    @GetMapping(value = "/{id}/ledger/export", produces = "text/csv")
    @PreAuthorize("hasAuthority('warehouseDetail.export')")
    void exportLedger(@RequestAttribute Actor actor, @PathVariable long id,
                      @ParameterObject @ModelAttribute InventoryLedgerExport filter, HttpServletResponse response)
            throws IOException {
        var units = SupplyAccess.units(actor, "warehouseDetail", "warehouseDetail.export");
        if (filter.from() != null && filter.to() != null && filter.from().isAfter(filter.to())) {
            throw BizException.badRequest("库存流水起始日期不能晚于截止日期");
        }
        var query = filter.query();
        var first = inventory.ledgerBatch(units, id, query, null, LEDGER_BATCH_SIZE);
        boolean success = false;
        try {
            filter.download(response, csv -> {
                var batch = first;
                while (!batch.isEmpty()) {
                    var keys = batch.stream().map(Inventory.Entry::skuId).distinct().map(Long::valueOf).toList();
                    var bySku = products.describe(skus.inventory(keys)).stream()
                            .collect(Collectors.toMap(Product::id, Function.identity()));
                    filter.write(csv, entries(batch), bySku);
                    if (batch.size() < LEDGER_BATCH_SIZE) {
                        break;
                    }
                    batch = inventory.ledgerBatch(units, id, query, batch.getLast(), LEDGER_BATCH_SIZE);
                }
            });
            success = true;
        } finally {
            staff.record(actor, "仓库管理", "导出库存流水", Long.toString(id), success);
        }
    }

    @Operation(summary = "下载调拨核货清单，不办理签收")
    @ApiResponse(responseCode = "200", description = "CSV 文件",
            content = @Content(mediaType = "text/csv", schema = @Schema(type = "string", format = "binary")))
    @GetMapping(value = "/transfers/{id}/export", produces = "text/csv")
    @PreAuthorize("hasAuthority('warehouseDetail.export')")
    void checklist(@RequestAttribute Actor actor, @PathVariable String id, @RequestParam long warehouseId,
                   HttpServletResponse response) throws IOException {
        var units = SupplyAccess.units(actor, "warehouseDetail", "warehouseDetail.export");
        long transferId;
        try {
            transferId = Long.parseLong(id);
        } catch (NumberFormatException invalid) {
            throw BizException.notFound("调拨单不存在或不在授权范围内");
        }
        var rows = inventory.checklist(units, warehouseId, transferId);
        writeChecklist(response, rows);
        staff.record(actor, "仓库管理", "下载核货清单", rows.getFirst().transferNo(),
                !response.getWriter().checkError());
    }

    @Operation(summary = "导出本仓全部待入库调拨行及空白核验栏")
    @ApiResponse(responseCode = "200", description = "CSV 文件",
            content = @Content(mediaType = "text/csv", schema = @Schema(type = "string", format = "binary")))
    @GetMapping(value = "/{id}/checklist/export", produces = "text/csv")
    @PreAuthorize("hasAuthority('warehouseDetail.export')")
    void pending(@RequestAttribute Actor actor, @PathVariable long id, HttpServletResponse response)
            throws IOException {
        var units = SupplyAccess.units(actor, "warehouseDetail", "warehouseDetail.export");
        writeChecklist(response, inventory.checklist(units, id, null));
        staff.record(actor, "仓库管理", "导出待收核货清单", Long.toString(id), !response.getWriter().checkError());
    }

    private void writeChecklist(HttpServletResponse response, List<Inventory.ChecklistRow> rows) throws IOException {
        var keys = rows.stream()
                .map(row -> Long.valueOf(row.skuId()))
                .distinct()
                .toList();
        var products = exportProducts(keys);
        var csv = new CsvExport(response, "transfer.csv", "调拨单", "转出仓", "收货仓", "地址", "承运商", "运单号",
                "来源批次", "规格编码", "商品", "规格", "箱规", "发出件数", "待核", "合格", "破损", "拒收", "短少",
                "本次实到", "本次合格", "差异说明", "核验人签字");
        for (var row : rows) {
            Product p = products.get(row.skuId());
            csv.row(row.transferNo(), row.fromName(), row.toName(), row.address(),
                    row.carrierName(), row.trackingNo(), row.lotId(),
                    p == null ? row.skuId() : p.skuCode(),
                    p == null ? "" : p.productName(), p == null ? "" : p.specSummary(),
                    Objects.toString(row.packQty(), ""), Integer.toString(row.shippedQty()),
                    Integer.toString(row.pending()), Integer.toString(row.qualifiedQty()),
                    Integer.toString(row.damagedQty()), Integer.toString(row.rejectedQty()),
                    Integer.toString(row.shortQty()), "", "", "", "");
        }
    }
}
