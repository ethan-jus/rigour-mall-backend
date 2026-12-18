package com.rigour.mall.web.admin.masterdata;

import static com.rigour.mall.identity.api.StaffPlatform.Scope.ALL;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rigour.mall.catalog.api.CategoryDirectory;
import com.rigour.mall.catalog.api.ProductDirectory;
import com.rigour.mall.config.GlobalExceptionHandler;
import com.rigour.mall.foundation.tabular.ImportColumns.Row;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import com.rigour.mall.usecase.masterdata.WorkbookImports;
import com.rigour.mall.web.admin.MasterDataMapper;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class CatalogWorkbookTest {
    private final StaffPlatform staff = mock(StaffPlatform.class);
    private final CategoryDirectory categories = mock(CategoryDirectory.class);
    private final ProductDirectory products = mock(ProductDirectory.class);
    private final WorkbookImports imports = mock(WorkbookImports.class);
    private final CategoryWorkbookController category = new CategoryWorkbookController(imports, staff, categories);
    private final MasterDataMapper inventory = mock(MasterDataMapper.class);
    private final SystemDictionaries dictionaries = mock(SystemDictionaries.class);
    private final ProductWorkbookController product = new ProductWorkbookController(
            imports, staff, products, categories, dictionaries, inventory);

    @Test
    void bothEndpointsRequireImportAndCreateAndNeverOverwrite() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(category, product)
                .setControllerAdvice(new GlobalExceptionHandler(staff)).build();
        var actor = new StaffPlatform.Actor(new StaffPlatform.Access(9, "test", "测试", 1,
                false, List.of(), Set.of(), Set.of(),
                Map.of("categories", ALL, "categories.create", ALL, "categories.import", ALL, "products", ALL)), "");
        var file = new MockMultipartFile("file", "test.csv", "text/csv",
                "品类名称*,品类简称,品类别名,品类描述\n台呢,,,\n台呢,,,\n".getBytes(StandardCharsets.UTF_8));
        when(categories.options(false)).thenReturn(List.of(
                new CategoryDirectory.CategoryOption(1, "C1", "台呢", "", false, false)));
        String root = "/api/admin/v1/master-data/";
        mvc.perform(multipart(root + "products/import").file(file).requestAttr("actor", actor)
                .param("mode", "CREATE").param("duplicate", "SKIP")).andExpect(status().isForbidden());
        mvc.perform(multipart(root + "categories/import").file(file).requestAttr("actor", actor)
                .param("mode", "UPSERT").param("duplicate", "OVERWRITE")).andExpect(status().isBadRequest());
        var result = mvc.perform(multipart(root + "categories/import").file(file).requestAttr("actor", actor)
                .param("mode", "CREATE").param("duplicate", "SKIP")).andExpect(status().isOk()).andReturn();
        assertThat(result.getResponse().getContentAsString()).contains("\"created\":0", "\"skipped\":2");
        verifyNoInteractions(imports, products);
    }

    @Test
    void skipsExistingSkuAndInFileDuplicatesWithoutDroppingDistinctSizes() {
        when(products.existingImportRows(any())).thenReturn(List.of(2));
        var rows = List.of(row(2, "EXISTING", "红"), row(3, "A1", "蓝"), row(4, "a1", "红"),
                row(5, "", "蓝"), row(6, "", "黑"), row(7, "", "黑"));
        assertThat(product.newRows(rows)).extracting(Row::number).containsExactly(3, 6);
    }

    @Test
    void exportsFollowPrototypeColumnsAndOnlySumAuthorizedUnits() {
        assertThat(category.exportColumns().headers()).containsExactly("品类名称", "品类 ID", "品类编码", "默认供应商",
                "关联商品数", "排序号", "品类状态", "发布状态", "更新时间");
        var item = mock(ProductDirectory.ProductItem.class);
        when(item.code()).thenReturn("P1");
        when(item.masterStatus()).thenReturn(ProductDirectory.MasterStatus.DRAFT);
        var actor = new StaffPlatform.Actor(new StaffPlatform.Access(1, "qa", "测试", 1, false, List.of(),
                Set.of(7L), Set.of(7L, 8L), Map.of("warehouseDetail", StaffPlatform.Scope.UNIT)), "");
        var noStock = new StaffPlatform.Actor(new StaffPlatform.Access(1, "qa", "测试", 1, false, List.of(),
                Set.of(), Set.of(7L, 8L), Map.of()), "");
        assertThat(product.exportColumns(noStock).values(item)[6]).isEmpty();
        verifyNoInteractions(inventory);
        when(inventory.stock(Set.of(7L))).thenReturn(List.of(
                new MasterDataMapper.Stock("P1", "SKU1", 4), new MasterDataMapper.Stock("P1", "SKU2", 1)));
        var columns = product.exportColumns(actor);
        assertThat(columns.headers()).containsExactly("商品名称", "供应商名称", "商品成本价", "商品销售价",
                "主计量单位", "整箱换算", "库存", "商品状态", "启用状态");
        assertThat(columns.values(item)[6]).isEqualTo("5");
    }

    private static Row row(int line, String code, String spec) {
        return new Row(line, Map.of("SKU编码", code, "已发布品类编码", "C1", "商品名称", "台呢", "规格", spec));
    }
}
