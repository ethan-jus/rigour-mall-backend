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
import java.util.List;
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

    private final SupplierDirectory suppliers;
    private final SystemDictionaries dictionaries;

    public SupplierWorkbookController(WorkbookImports imports, StaffPlatform staff,
            SupplierDirectory suppliers, SystemDictionaries dictionaries) {
        super("suppliers", "SUPPLIER", List.of("供应商全称*", "供应商简称", "统一社会信用代码", "注册地址"), imports, staff);
        this.suppliers = suppliers;
        this.dictionaries = dictionaries;
    }

    @Override
    protected Consumer<Row> importer(long operator) {
        return row -> {
            String credit = row.get("统一社会信用代码");
            if (!credit.isEmpty() && !credit.matches("[A-Za-z0-9]{18}")) {
                throw BizException.badRequest("统一社会信用代码须为 18 位字母或数字");
            }
            suppliers.create(new SupplierDirectory.SupplierSaveCommand(
                    null, row.get("供应商全称"), row.get("供应商简称"), null, null, null, null, null, null,
                    SupplierDirectory.CooperationStatus.PENDING_REVIEW, false, credit, row.get("注册地址"),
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
        var names = dictionaries.options(List.of("supplier_type", "supplier_level", "supplier_status"), true);
        BiFunction<String, String, String> label = (type, code) -> names.get(type).stream()
                .filter(o -> o.code().equals(code)).map(DictOption::label).findFirst().orElse(code);
        return new ExportColumns<SupplierItem>(List.of(
                column("供应商编码", SupplierItem::supplierCode), column("供应商名称", SupplierItem::name),
                column("简称", SupplierItem::shortName), column("类型", s -> label.apply("supplier_type", s.supplierType())),
                column("等级", s -> label.apply("supplier_level", s.supplierLevel())),
                column("主营供货品类", SupplierItem::mainCategoryName),
                column("合作状态", s -> label.apply("supplier_status", s.cooperationStatus().name())),
                column("启用", s -> s.enabled() ? "是" : "否"), column("可供项数", SupplierItem::offerCount)));
    }
}
