package com.rigour.mall.web.admin.masterdata;

import static com.rigour.mall.foundation.tabular.ExportColumns.column;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.foundation.tabular.ExportColumns;
import com.rigour.mall.foundation.tabular.ImportColumns.Row;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.supply.api.SupplierDirectory;
import com.rigour.mall.supply.api.SupplierDirectory.SupplierItem;
import com.rigour.mall.usecase.dictionary.DictOption;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import com.rigour.mall.usecase.masterdata.WorkbookImports;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.rigour.mall.foundation.tabular.ImportColumns;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.identity.api.StaffPlatform.Scope;
import com.rigour.mall.supply.api.SupplierDirectory.ImportTarget;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import java.io.IOException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "供应商批量操作")
@RestController
@RequestMapping("/api/admin/v1/master-data/suppliers")
public class SupplierWorkbookController extends MasterWorkbookController<SupplierItem, SupplierWorkbookController.Filter> {
    public record Filter(String keyword, String supplierType, SupplierDirectory.CooperationStatus cooperationStatus,
            String supplierLevel, String mainCategoryName, String mainCategoryCode, Boolean enabled) {}

    private static final ImportColumns COLUMNS = new ImportColumns(List.of(
            "供应商全称*", "供应商简称*", "统一社会信用代码*", "注册地址"));
    private final WorkbookImports imports;
    private final SupplierDirectory suppliers;
    private final SystemDictionaries dictionaries;

    public SupplierWorkbookController(WorkbookImports imports, StaffPlatform staff,
            SupplierDirectory suppliers, SystemDictionaries dictionaries) {
        super("suppliers", "SUPPLIER", COLUMNS.headers(), imports, staff);
        this.imports = imports;
        this.suppliers = suppliers;
        this.dictionaries = dictionaries;
    }

    public enum Mode { CREATE, UPSERT }
    public enum Duplicate { SKIP, OVERWRITE }
    @Schema(name = "SupplierImportReport")
    public record Report(int created, int updated, int skipped) {}

    @Override
    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE, params = {"!mode", "!duplicate"})
    public Result upload(@RequestAttribute Actor actor, @RequestParam("file") MultipartFile file) throws IOException {
        return new Result(uploadWithOptions(actor, file, Mode.CREATE, Duplicate.SKIP).created());
    }

    @Operation(summary = "按统一社会信用代码批量新增或更新供应商基础资料")
    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE, params = {"mode", "duplicate"})
    public Report uploadWithOptions(@RequestAttribute Actor actor, @RequestParam("file") MultipartFile file,
            @RequestParam("mode") Mode mode, @RequestParam("duplicate") Duplicate duplicate) throws IOException {
        boolean overwrite = mode == Mode.UPSERT && duplicate == Duplicate.OVERWRITE;
        var permissions = actor.access().permissions();
        if (permissions.get("suppliers") != Scope.ALL || permissions.get("suppliers.import") != Scope.ALL
                || permissions.get("suppliers.create") != Scope.ALL || overwrite && permissions.get("suppliers.edit") != Scope.ALL) {
            throw BizException.forbidden("没有供应商批量导入或覆盖权限");
        }
        if ((mode == Mode.UPSERT) != (duplicate == Duplicate.OVERWRITE)) {
            throw BizException.badRequest("仅新增时请选择跳过，更新已有数据时请选择覆盖");
        }
        var batch = ClubImportReader.read(COLUMNS, file);
        var unique = new LinkedHashMap<String, Row>();
        for (Row row : batch.rows()) {
            String code = credit(row);
            if (!code.matches("[A-Z0-9]{18}")) {
                throw BizException.badRequest("第 " + row.number() + " 行，统一社会信用代码须为 18 位字母或数字");
            }
            if (overwrite) unique.put(code, row);
            else unique.putIfAbsent(code, row);
        }
        var existing = new HashMap<String, ImportTarget>();
        for (var target : suppliers.importTargets(List.copyOf(unique.keySet()))) {
            String code = target.creditCode().strip().toUpperCase(Locale.ROOT);
            if (existing.putIfAbsent(code, target) != null && overwrite) {
                throw BizException.stateConflict("第 " + unique.get(code).number() + " 行信用代码对应多家供应商，无法覆盖");
            }
        }
        if (!overwrite) unique.keySet().removeAll(existing.keySet());
        var rows = List.copyOf(unique.values());
        long operator = actor.access().id();
        var create = importer(operator);
        if (!rows.isEmpty()) {
            imports.save(actor, overwrite ? "SUPPLIER_UPSERT" : "SUPPLIER", batch.bytes(), rows, row -> {
                var target = existing.get(credit(row));
                if (target == null) create.accept(row);
                else suppliers.updateImportedBasics(target, row.get("供应商全称"), row.get("供应商简称"),
                        row.get("注册地址"), operator);
            });
        }
        int updated = overwrite ? existing.size() : 0;
        return new Report(rows.size() - updated, updated, batch.rows().size() - rows.size());
    }

    private static String credit(Row row) {
        return row.get("统一社会信用代码").toUpperCase(Locale.ROOT);
    }

    @Override
    protected Consumer<Row> importer(long operator) {
        return row -> {
            String credit = credit(row);
            suppliers.create(new SupplierDirectory.SupplierSaveCommand(
                    null, row.get("供应商全称"), row.get("供应商简称"), null, null, null, null, null, null,
                    SupplierDirectory.CooperationStatus.PAUSED, false, credit, row.get("注册地址"),
                    null, null, null, null, null, null, 0, null, null, null, null,
                    false, false, null, List.of(), List.of(), List.of(), List.of()), operator);
        };
    }

    @Override
    protected PageResponse<SupplierItem> page(Filter f, int page, int size) {
        return suppliers.list(new SupplierDirectory.SupplierFilter(f.keyword(), f.supplierType(),
                f.cooperationStatus(), f.supplierLevel(), f.mainCategoryName(), f.mainCategoryCode(), f.enabled(), page, size));
    }

    @Override
    protected ExportColumns<SupplierItem> exportColumns() {
        var names = dictionaries.options(List.of("supplier_type", "supplier_level", "settlement_mode"), true);
        BiFunction<String, String, String> label = (type, code) -> names.getOrDefault(type, List.of()).stream()
                .filter(o -> o.code().equals(code)).map(DictOption::label).findFirst().orElse(code);
        return new ExportColumns<SupplierItem>(List.of(
                column("供应商名称", SupplierItem::name), column("供应商编码", SupplierItem::supplierCode),
                column("供应商类型", s -> label.apply("supplier_type", s.supplierType())),
                column("供应商等级", s -> label.apply("supplier_level", s.supplierLevel())),
                column("主营供货品类", SupplierItem::mainCategoryName), column("可供应商品", SupplierItem::offerCount),
                column("法人", SupplierItem::legalPerson), column("法人电话", SupplierItem::legalPhone),
                column("结算方式", s -> label.apply("settlement_mode", s.settlementMode())),
                column("账期天数", SupplierItem::settlementDays),
                column("供应商状态", s -> switch (s.cooperationStatus()) {
                    case COOPERATING -> "合作中";
                    case PAUSED, TERMINATED -> "停止合作";
                }),
                column("启用状态", s -> s.enabled() ? "启用" : "停用"),
                column("更新时间", s -> s.updatedAt() == null ? "" : s.updatedAt().plusHours(8)
                        .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")))));
    }
}
