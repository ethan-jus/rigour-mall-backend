package com.rigour.mall.web.admin.masterdata;

import static com.rigour.mall.foundation.tabular.ExportColumns.column;

import com.rigour.mall.catalog.api.CategoryDirectory;
import com.rigour.mall.catalog.api.ProductDirectory;
import com.rigour.mall.catalog.api.ProductDirectory.ProductItem;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.foundation.tabular.ExportColumns;
import com.rigour.mall.foundation.tabular.ImportColumns.Row;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.usecase.dictionary.DictOption;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import com.rigour.mall.usecase.masterdata.WorkbookImports;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.math.BigDecimal;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "商品批量操作")
@RestController
@RequestMapping("/api/admin/v1/master-data/products")
public class ProductWorkbookController extends MasterWorkbookController<ProductItem, ProductWorkbookController.Filter> {
    public record Filter(String keyword, Long categoryId, ProductDirectory.MasterStatus masterStatus,
            Long supplierId, Boolean enabled) {}

    private final ProductDirectory products;
    private final CategoryDirectory categories;
    private final SystemDictionaries dictionaries;

    public ProductWorkbookController(WorkbookImports imports, StaffPlatform staff,
            ProductDirectory products, CategoryDirectory categories, SystemDictionaries dictionaries) {
        super("products", "SPU", List.of("商品名称*", "已发布品类编码*", "主单位*", "规格*",
                "售价*", "成本价", "每箱件数", "SKU编码"), imports, staff);
        this.products = products;
        this.categories = categories;
        this.dictionaries = dictionaries;
    }

    @Override
    protected Consumer<Row> importer(long operator) {
        var ids = categories.options(true).stream().filter(CategoryDirectory.CategoryOption::published)
                .collect(Collectors.toMap(CategoryDirectory.CategoryOption::code, CategoryDirectory.CategoryOption::id));
        var units = dictionaries.options(List.of("product_unit")).get("product_unit");
        return row -> {
            Long category = ids.get(row.get("已发布品类编码"));
            if (category == null) {
                throw BizException.badRequest("找不到启用且已发布的品类编码");
            }
            String unit = row.get("主单位");
            String code = units.stream().filter(i -> i.code().equals(unit) || i.label().equals(unit))
                    .findFirst().orElseThrow(() -> BizException.badRequest("请选择已启用的主计量单位")).code();
            int box;
            try {
                box = row.get("每箱件数").isBlank() ? 1 : Integer.parseInt(row.get("每箱件数"));
            } catch (NumberFormatException ex) {
                throw BizException.badRequest("每箱件数须为整数");
            }
            var sku = new ProductDirectory.SkuInput(null, row.get("SKU编码"), row.get("规格"), price(row.get("售价")),
                    row.get("成本价").isBlank() ? null : price(row.get("成本价")), box, "PIECE", 1, null,
                    ProductDirectory.SkuStatus.ENABLED);
            products.create(new ProductDirectory.ProductSaveCommand(null, row.get("商品名称"), null, category,
                    null, null, null, null, code, null, box, null, false, null, null, null,
                    ProductDirectory.MasterStatus.DRAFT, false, List.of(), List.of(sku)), operator);
        };
    }

    private static BigDecimal price(String value) {
        if (!value.matches("[0-9]{1,16}([.][0-9]{1,2})?")) {
            throw BizException.badRequest("价格须为最多两位小数的金额");
        }
        return new BigDecimal(value);
    }

    @Override
    protected PageResponse<ProductItem> page(Filter f, int page, int size) {
        return products.list(new ProductDirectory.ProductFilter(f.keyword(), f.categoryId(),
                f.masterStatus(), f.supplierId(), f.enabled(), page, size));
    }

    @Override
    protected ExportColumns<ProductItem> exportColumns() {
        var names = dictionaries.options(List.of("product_unit"), true).get("product_unit").stream()
                .collect(Collectors.toMap(DictOption::code, DictOption::label));
        return new ExportColumns<ProductItem>(List.of(
                column("商品编码", ProductItem::code), column("商品名称", ProductItem::name),
                column("简称", ProductItem::shortName), column("品类", ProductItem::categoryName),
                column("品牌", ProductItem::brandName), column("单位", p -> names.getOrDefault(p.unitName(), p.unitName())),
                column("状态", p -> switch (p.masterStatus()) {
                    case DRAFT -> "草稿";
                    case ACTIVE -> "可售";
                    case DISCONTINUED -> "停售";
                }), column("启用", p -> p.enabled() ? "是" : "否"), column("规格数", ProductItem::skuCount),
                column("最低售价", ProductItem::minBasePrice)));
    }
}
