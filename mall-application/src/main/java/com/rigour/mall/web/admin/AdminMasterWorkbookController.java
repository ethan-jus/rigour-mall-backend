package com.rigour.mall.web.admin;

import com.rigour.mall.catalog.api.CategoryDirectory;
import com.rigour.mall.catalog.api.ProductDirectory;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import com.rigour.mall.usecase.dictionary.DictOption;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.supply.api.SupplierDirectory;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.stream.Collectors;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/admin/v1/master-data/{module}")
@PreAuthorize("isAuthenticated()")
public class AdminMasterWorkbookController {
    private static final Map<String, String[]> HEADERS = Map.of(
            "suppliers", new String[]{"供应商全称*", "供应商简称", "统一社会信用代码", "注册地址"},
            "categories", new String[]{"品类名称*", "品类简称", "品类别名", "品类描述"},
            "products", new String[]{"商品名称*", "已发布品类编码*", "主单位*", "规格*", "售价*", "成本价", "每箱件数", "SKU编码"});
    private final SupplierDirectory suppliers;
    private final CategoryDirectory categories;
    private final ProductDirectory products;
    private final StaffPlatform staff;
    private final SystemDictionaries dictionaries;

    public AdminMasterWorkbookController(SupplierDirectory suppliers, CategoryDirectory categories,
            ProductDirectory products, StaffPlatform staff, SystemDictionaries dictionaries) {
        this.dictionaries = dictionaries;
        this.suppliers = suppliers;
        this.categories = categories;
        this.products = products;
        this.staff = staff;
    }

    private static void authorize(Actor actor, String module, String action) {
        var permissions = actor.access().permissions();
        if (!HEADERS.containsKey(module) || !permissions.containsKey(module)
                || !permissions.containsKey(module + "." + action)
                || ("import".equals(action) && !permissions.containsKey(module + ".create"))) {
            throw BizException.forbidden("没有该主档的批量操作权限");
        }
    }

    @GetMapping("/template")
    public void template(@RequestAttribute Actor actor, @PathVariable String module, HttpServletResponse response)
            throws IOException {
        authorize(actor, module, "import");
        var header = HEADERS.get(module);
        try (var book = new ExcelExport(header)) {
            for (int i = 0; i < header.length; i++) book.textColumn(i);
            book.write(response, module + "-template.xlsx");
        }
    }

    @PostMapping("/import")
    @Transactional
    public Map<String, Integer> upload(@RequestAttribute Actor actor, @PathVariable String module,
            @RequestParam MultipartFile file) {
        authorize(actor, module, "import");
        if (file.isEmpty() || file.getSize() > 2 * 1024 * 1024) {
            throw BizException.badRequest("请选择不超过 2 MB 的 xlsx 模板文件");
        }
        var header = HEADERS.get(module);
        var records = new java.util.LinkedHashMap<Integer, String[]>();
        try (var input = file.getInputStream(); var book = new XSSFWorkbook(input)) {
            if (book.getNumberOfSheets() != 1 || book.getSheetAt(0).getLastRowNum() > 500) {
                throw BizException.badRequest("仅支持单个工作表，最多 500 行数据");
            }
            var sheet = book.getSheetAt(0);
            if (!Arrays.equals(header, values(sheet.getRow(0), header.length))) {
                throw BizException.badRequest("表头不匹配，请下载对应模板并保留首行");
            }
            for (var row : sheet) {
                if (row.getRowNum() == 0) continue;
                String[] data = values(row, header.length);
                if (Arrays.stream(data).anyMatch(v -> !v.isEmpty())) records.put(row.getRowNum() + 1, data);
            }
        } catch (BizException ex) {
            throw ex;
        } catch (IOException | RuntimeException ex) {
            throw BizException.badRequest("无法读取文件，请使用未加密的 xlsx 模板");
        }
        if (records.isEmpty()) throw BizException.badRequest("没有可导入的数据行");
        Map<String, Long> ids = module.equals("products")
                ? categories.options(true).stream().filter(CategoryDirectory.CategoryOption::published)
                        .collect(Collectors.toMap(CategoryDirectory.CategoryOption::code, CategoryDirectory.CategoryOption::id))
                : Map.of();
        var units = module.equals("products") ? dictionaries.options(List.of("product_unit")).get("product_unit") : List.<DictOption>of();
        records.forEach((line, data) -> {
            try {
                for (int i = 0; i < header.length; i++) {
                    if (header[i].endsWith("*") && data[i].isEmpty()) {
                        throw BizException.badRequest(header[i] + " 不能为空");
                    }
                }
                if (module.equals("products")) {
                    String unit = data[2];
                    data[2] = units.stream().filter(i -> i.code().equals(unit) || i.label().equals(unit))
                            .findFirst().orElseThrow(() -> BizException.badRequest("请选择已启用的主计量单位")).code();
                }
                create(module, data, actor.access().id(), ids);
            } catch (BizException ex) {
                throw BizException.badRequest("第 " + line + " 行，" + ex.getMessage());
            } catch (NumberFormatException | ArithmeticException ex) {
                throw BizException.badRequest("第 " + line + " 行，价格须为最多两位小数的金额，每箱件数须为整数");
            }
        });
        staff.record(actor, "主档管理", "批量新增", module + " · " + records.size() + " 条", true);
        return Map.of("created", records.size());
    }

    private static String[] values(Row row, int width) {
        var data = new String[width];
        Arrays.fill(data, "");
        if (row == null) return data;
        for (var cell : row) {
            if (cell.getCellType() == CellType.BLANK) continue;
            if (cell.getColumnIndex() >= width || cell.getCellType() != CellType.STRING
                    && cell.getCellType() != CellType.NUMERIC) {
                throw BizException.badRequest("第 " + (row.getRowNum() + 1) + " 行，请勿增加列、填写公式或错误值");
            }
            data[cell.getColumnIndex()] = cell.getCellType() == CellType.STRING
                    ? cell.getStringCellValue().strip()
                    : BigDecimal.valueOf(cell.getNumericCellValue()).stripTrailingZeros().toPlainString();
        }
        return data;
    }

    private void create(String module, String[] d, long operatorId, Map<String, Long> ids) {
        switch (module) {
            case "suppliers" -> {
                if (!d[2].isEmpty() && !d[2].matches("[A-Za-z0-9]{18}")) {
                    throw BizException.badRequest("统一社会信用代码须为 18 位字母或数字");
                }
                suppliers.create(new SupplierDirectory.SupplierSaveCommand(
                    null, d[0], d[1], null, null, null, null, null, null, SupplierDirectory.CooperationStatus.PENDING_REVIEW,
                    false, d[2], d[3], null, null, null, null, null, null, 0, null, null, null, null,
                    false, false, null, List.of(), List.of(), List.of(), List.of()), operatorId);
            }
            case "categories" -> categories.create(new CategoryDirectory.CategorySaveCommand(
                    null, d[0], d[1], d[2], null, d[3], null, 0, null, null, CategoryDirectory.CategoryStatus.DRAFT, false),
                    operatorId);
            case "products" -> {
                Long category = ids.get(d[1]);
                if (category == null) throw BizException.badRequest("找不到启用且已发布的品类编码");
                int box = d[6].isBlank() ? 1 : Integer.parseInt(d[6]);
                var sku = new ProductDirectory.SkuInput(null, d[7], d[3], price(d[4]),
                        d[5].isBlank() ? null : price(d[5]), box, "PIECE", 1, null, ProductDirectory.SkuStatus.ENABLED);
                products.create(new ProductDirectory.ProductSaveCommand(null, d[0], null, category, null, null, null,
                        null, d[2], null, box, null, false, null, null, null, ProductDirectory.MasterStatus.DRAFT,
                        false, List.of(), List.of(sku)), operatorId);
            }
            default -> throw BizException.badRequest("未知主档");
        }
    }

    private static BigDecimal price(String value) {
        if (!value.matches("[0-9]{1,16}(\\.[0-9]{1,2})?")) throw new NumberFormatException();
        return new BigDecimal(value);
    }

    public record Filter(String keyword, String supplierType, SupplierDirectory.CooperationStatus cooperationStatus,
            String supplierLevel, String mainCategoryName, String mainCategoryCode, Boolean enabled, CategoryDirectory.CategoryStatus status,
            Boolean published, Long categoryId, ProductDirectory.MasterStatus masterStatus, Long supplierId) {}

    @GetMapping("/export")
    @Transactional
    public void export(@RequestAttribute Actor actor, @PathVariable String module, Filter f,
            HttpServletResponse response) throws IOException {
        authorize(actor, module, "export");
        try (var book = switch (module) {
            case "suppliers" -> new ExcelExport("供应商编码", "供应商名称", "简称", "类型", "等级", "主营供货品类", "合作状态", "启用", "可供项数");
            case "categories" -> new ExcelExport("品类编码", "品类名称", "简称", "别名", "排序", "状态", "已发布", "商品数");
            default -> new ExcelExport("商品编码", "商品名称", "简称", "品类", "品牌", "单位", "状态", "启用", "规格数", "最低售价");
        }) {
            var groups = dictionaries.options(List.of("supplier_type", "supplier_level", "supplier_status", "product_unit"), true);
            java.util.function.BiFunction<String, String, String> label = (type, code) -> groups.get(type).stream()
                    .filter(o -> o.code().equals(code)).map(DictOption::label).findFirst().orElse(code);
            long count = switch (module) {
                case "suppliers" -> write(book, page -> suppliers.list(new SupplierDirectory.SupplierFilter(
                        f.keyword(), f.supplierType(), f.cooperationStatus(), f.supplierLevel(), f.mainCategoryName(), f.mainCategoryCode(),
                        f.enabled(), page, 100)), s -> new String[]{s.supplierCode(), s.name(), s.shortName(), label.apply("supplier_type", s.supplierType()),
                        label.apply("supplier_level", s.supplierLevel()), s.mainCategoryName(),
                        label.apply("supplier_status", s.cooperationStatus().name()), s.enabled() ? "是" : "否", Long.toString(s.offerCount())});
                case "categories" -> write(book, page -> categories.list(new CategoryDirectory.CategoryFilter(
                        f.keyword(), f.status(), f.published(), page, 100)), c -> new String[]{c.code(), c.name(), c.shortName(),
                        c.alias(), Integer.toString(c.sortOrder()), switch (c.status()) {
                            case DRAFT -> "草稿";
                            case ENABLED -> "启用";
                            case DISABLED -> "停用";
                            case ARCHIVED -> "归档";
                        }, c.published() ? "是" : "否", Long.toString(c.productCount())});
                default -> write(book, page -> products.list(new ProductDirectory.ProductFilter(f.keyword(), f.categoryId(),
                        f.masterStatus(), f.supplierId(), f.enabled(), page, 100)), p -> new String[]{p.code(), p.name(),
                        p.shortName(), p.categoryName(), p.brandName(), label.apply("product_unit", p.unitName()), switch (p.masterStatus()) {
                            case DRAFT -> "草稿";
                            case ACTIVE -> "可售";
                            case DISCONTINUED -> "停售";
                        }, p.enabled() ? "是" : "否", Long.toString(p.skuCount()),
                        p.minBasePrice() == null ? "" : p.minBasePrice().toPlainString()});
            };
            staff.record(actor, "主档管理", "导出列表", module + " · " + count + " 条", true);
            book.write(response, module + ".xlsx");
        }
    }

    private static <T> long write(ExcelExport book, IntFunction<PageResponse<T>> load, Function<T, String[]> row) {
        long count = 0;
        for (int page = 1; ; page++) {
            var result = load.apply(page);
            if (result.total() > 50000) throw BizException.badRequest("导出超过 5 万条，请缩小筛选范围");
            for (var item : result.items()) book.row(row.apply(item));
            count += result.items().size();
            if (count >= result.total() || result.items().isEmpty()) return count;
        }
    }
}
