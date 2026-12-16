package com.rigour.mall.web.admin.masterdata;

import static com.rigour.mall.foundation.tabular.ExportColumns.column;

import com.rigour.mall.catalog.api.CategoryDirectory;
import com.rigour.mall.catalog.api.CategoryDirectory.CategoryItem;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.foundation.tabular.ExportColumns;
import com.rigour.mall.foundation.tabular.ImportColumns.Row;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.usecase.masterdata.WorkbookImports;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.function.Consumer;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "品类批量操作")
@RestController
@RequestMapping("/api/admin/v1/master-data/categories")
public class CategoryWorkbookController extends MasterWorkbookController<CategoryItem, CategoryWorkbookController.Filter> {
    public record Filter(String keyword, CategoryDirectory.CategoryStatus status, Boolean published) {}

    private final CategoryDirectory categories;

    public CategoryWorkbookController(WorkbookImports imports, StaffPlatform staff,
            CategoryDirectory categories) {
        super("categories", "CATEGORY", List.of("品类名称*", "品类简称", "品类别名", "品类描述"), imports, staff);
        this.categories = categories;
    }

    @Override
    protected Consumer<Row> importer(long operator) {
        return row -> categories.create(new CategoryDirectory.CategorySaveCommand(
                null, row.get("品类名称"), row.get("品类简称"), row.get("品类别名"), null, row.get("品类描述"),
                null, 0, null, null, CategoryDirectory.CategoryStatus.DRAFT, false), operator);
    }

    @Override
    protected PageResponse<CategoryItem> page(Filter f, int page, int size) {
        return categories.list(new CategoryDirectory.CategoryFilter(f.keyword(), f.status(), f.published(), page, size));
    }

    @Override
    protected ExportColumns<CategoryItem> exportColumns() {
        return new ExportColumns<CategoryItem>(List.of(
                column("品类编码", CategoryItem::code), column("品类名称", CategoryItem::name),
                column("简称", CategoryItem::shortName), column("别名", CategoryItem::alias),
                column("排序", CategoryItem::sortOrder), column("状态", c -> switch (c.status()) {
                    case DRAFT -> "草稿";
                    case ENABLED -> "启用";
                    case DISABLED -> "停用";
                    case ARCHIVED -> "归档";
                }), column("已发布", c -> c.published() ? "是" : "否"), column("商品数", CategoryItem::productCount)));
    }
}
