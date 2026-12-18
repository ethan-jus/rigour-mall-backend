package com.rigour.mall.web.admin.masterdata;

import static com.rigour.mall.foundation.tabular.ExportColumns.column;
import static com.rigour.mall.identity.api.StaffPlatform.Scope.ALL;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rigour.mall.catalog.api.CategoryDirectory;
import com.rigour.mall.catalog.api.ProductDirectory;
import com.rigour.mall.config.GlobalExceptionHandler;
import com.rigour.mall.customer.api.ClubDirectory;
import com.rigour.mall.customer.api.ClubDirectory.ClubItem;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.foundation.tabular.ExportColumns;
import com.rigour.mall.foundation.tabular.ImportColumns;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.identity.api.StaffPlatform.Scope;
import com.rigour.mall.identity.api.UserDirectory;
import com.rigour.mall.identity.api.UserDirectory.UserItem;
import com.rigour.mall.identity.api.UserDirectory.UserStatus;
import com.rigour.mall.supply.api.SupplierDirectory;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import com.rigour.mall.usecase.masterdata.WorkbookImports;
import com.rigour.mall.web.admin.MasterDataMapper;
import com.rigour.mall.web.admin.CsvExport;
import com.rigour.mall.web.admin.identity.AdminUserController;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class WorkbookControllerTest {
    private static final String ROOT = "/api/admin/v1/master-data/";
    private final StaffPlatform staff = mock(StaffPlatform.class);
    private final ClubDirectory clubs = mock(ClubDirectory.class);
    private final SystemDictionaries dictionaries = mock(SystemDictionaries.class);
    private final WorkbookImports imports = mock(WorkbookImports.class);
    private final ClubWorkbookController controller = new ClubWorkbookController(imports, staff, clubs, dictionaries);

    private static Actor actor(Map<String, Scope> grants) {
        return new Actor(new StaffPlatform.Access(9, "test", "测试", 1, false, List.of(), Set.of(), Set.of(), grants), "");
    }

    @Test
    void noClubBulkAccessFromCreateUserExportOrPartialScope() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler(staff)).build();
        var limited = actor(Map.of("clubs", ALL, "clubs.create", ALL, "users.export", ALL, "clubs.export", Scope.UNIT));
        mvc.perform(get(ROOT + "clubs/template").requestAttr("actor", limited)).andExpect(status().isForbidden());
        mvc.perform(get(ROOT + "clubs/export").requestAttr("actor", limited)).andExpect(status().isForbidden());
        mvc.perform(multipart(ROOT + "clubs/import").file("file", new byte[]{1}).requestAttr("actor", limited))
                .andExpect(status().isForbidden());
        verifyNoInteractions(imports, clubs, dictionaries);
    }

    @Test
    void sameTemplateRoundTripsAndUsesTheDeclaredClubFields() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(controller).build();
        var actor = actor(Map.of("clubs", ALL, "clubs.create", ALL, "clubs.import", ALL));
        byte[] content = mvc.perform(get(ROOT + "clubs/template").requestAttr("actor", actor))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        try (var book = new XSSFWorkbook(new ByteArrayInputStream(content))) {
            var sheet = book.getSheetAt(0);
            assertThat(sheet.getRow(0).getCell(0).getStringCellValue()).isEqualTo("俱乐部编码*");
            assertThat(sheet.getColumnStyle(0).getDataFormatString()).isEqualTo("@");
            var row = sheet.createRow(3);
            String[] values = {"0012", "测试俱乐部", "负责人", "13900000001", "410000", "410300", "410311", "测试路", "", "店长", "13900000002"};
            for (int i = 0; i < values.length; i++) {
                row.createCell(i).setCellValue(values[i]);
            }
            when(imports.save(eq(actor), eq("CLUB"), any(), any(), any())).thenAnswer(call -> {
                List<ImportColumns.Row> rows = call.getArgument(3);
                assertThat(rows.getFirst().number()).isEqualTo(4);
                java.util.function.Consumer<ImportColumns.Row> create = call.getArgument(4);
                rows.forEach(create);
                return rows.size();
            });
            var file = new org.springframework.mock.web.MockMultipartFile("file", "clubs.xlsx", null, bytes(book));
            var result = mvc.perform(multipart(ROOT + "clubs/import").file(file).requestAttr("actor", actor))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertThat(result).contains("\"created\":1");
            verify(clubs).create(new ClubDirectory.ClubSaveCommand("0012", null, "测试俱乐部",
                    ClubDirectory.ClubStatus.ENABLED, "", "410000", "410300", "410311", "测试路",
                    "负责人", "13900000001", null, null, null,
                    List.of(new ClubDirectory.ManagerInput("店长", "13900000002")), null), 9L);
        }
    }

    @Test
    void clubCsvIgnoresExistingAndRepeatedCodesAndDoesNotOverwriteRoles() throws Exception {
        var actor = actor(Map.of("clubs", ALL, "clubs.create", ALL, "clubs.import", ALL));
        String header = "俱乐部编码*,俱乐部名称*,负责人姓名*,负责人电话*,省编码*,市编码*,区县编码*,详细地址*,等级编码,店长姓名*,店长电话*";
        String fields = ",测试俱乐部,负责人,13900000001,410000,410300,410311,测试路,,店长,13900000002";
        var file = new org.springframework.mock.web.MockMultipartFile("file", "clubs.csv", "text/csv",
                ("\uFEFF" + header + "\nold" + fields + "\nnew" + fields + "\nNEW" + fields)
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        when(clubs.existingCodes(List.of("OLD", "NEW"))).thenReturn(List.of("OLD"), List.of("OLD", "NEW"));
        when(imports.save(eq(actor), eq("CLUB"), any(), any(), any())).thenAnswer(call -> {
            List<ImportColumns.Row> rows = call.getArgument(3);
            assertThat(rows).hasSize(1);
            assertThat(rows.getFirst().number()).isEqualTo(3);
            assertThat(rows.getFirst().get("俱乐部编码")).isEqualTo("new");
            return rows.size();
        });
        assertThat(controller.upload(actor, file).created()).isOne();
        assertThat(controller.upload(actor, file).created()).isZero();
        verify(imports).save(eq(actor), eq("CLUB"), any(), any(), any());
    }

    @Test
    void clubLegacyExcelAcceptsTextAndRejectsFormulasAndCsvOverLimit() throws Exception {
        var columns = new ImportColumns(List.of("编码*"));
        try (var book = new org.apache.poi.hssf.usermodel.HSSFWorkbook()) {
            var sheet = book.createSheet();
            sheet.createRow(0).createCell(0).setCellValue("编码*");
            var cell = sheet.createRow(1).createCell(0);
            cell.setCellValue("00001");
            var bytes = new ByteArrayOutputStream();
            book.write(bytes);
            var file = new org.springframework.mock.web.MockMultipartFile("file", "test.xls", null, bytes.toByteArray());
            assertThat(ClubImportReader.read(columns, file).rows().getFirst().get("编码")).isEqualTo("00001");
            cell.setCellFormula("2+3");
            bytes.reset();
            book.write(bytes);
            var formula = new org.springframework.mock.web.MockMultipartFile("file", "test.xls", null, bytes.toByteArray());
            assertThatThrownBy(() -> ClubImportReader.read(columns, formula)).hasMessageContaining("公式");
        }
        var tooMany = new org.springframework.mock.web.MockMultipartFile("file", "test.csv", null,
                ("编码*\n" + "CLB01\n".repeat(501)).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThatThrownBy(() -> ClubImportReader.read(columns, tooMany)).hasMessageContaining("500");
    }

    @Test
    void exportBindsTheConcreteFilterAndDoesNotExposeRawPhoneOrFormula() throws Exception {
        var categories = mock(CategoryDirectory.class);
        var products = mock(ProductDirectory.class);
        var mvc = MockMvcBuilders.standaloneSetup(controller,
                new CategoryWorkbookController(imports, staff, categories),
                new SupplierWorkbookController(imports, staff, mock(SupplierDirectory.class), dictionaries),
                new ProductWorkbookController(imports, staff, products, categories, dictionaries, mock(MasterDataMapper.class))).build();
        var actor = actor(Map.of("clubs", ALL, "clubs.export", ALL, "products", ALL, "products.export", ALL));
        var item = mock(ClubItem.class);
        when(item.ownerPhone()).thenReturn("13900000001");
        when(item.name()).thenReturn("=1+1");
        when(item.levelCode()).thenReturn("NORMAL");
        when(dictionaries.options(List.of("club_tier"), true)).thenReturn(Map.of("club_tier", List.of()));
        when(clubs.list(any())).thenReturn(PageResponse.of(List.of(item), 1, 1, 100));
        var response = mvc.perform(get(ROOT + "clubs/export").requestAttr("actor", actor)
                .param("keyword", "门店").param("levelCode", "C").param("cityCode", "410300")
                .param("status", "DISABLED").param("ordered", "false"))
                .andExpect(status().isOk()).andReturn().getResponse();
        verify(clubs).list(new ClubDirectory.ClubFilter("门店", "C", false, "410300", ClubDirectory.ClubStatus.DISABLED, 1, 100));
        try (var book = new XSSFWorkbook(new ByteArrayInputStream(response.getContentAsByteArray()))) {
            var row = book.getSheetAt(0).getRow(1);
            var headers = new ArrayList<String>();
            book.getSheetAt(0).getRow(0).forEach(cell -> headers.add(cell.getStringCellValue()));
            assertThat(headers).containsExactly("俱乐部名称", "省市", "负责人", "负责人电话", "等级", "已购商品总数",
                    "已购金额", "已购订单数", "账期订单数", "账期未付金额", "售后数量", "申请开票数量");
            assertThat(row.getCell(0).getCellType()).isEqualTo(CellType.STRING);
            assertThat(row.getCell(3).getStringCellValue()).isEqualTo("139****0001");
        }
        when(dictionaries.options(List.of("product_unit", "product_aux_unit"), true)).thenReturn(Map.of("product_unit", List.of()));
        when(products.list(any())).thenReturn(PageResponse.of(List.of(), 0, 1, 100));
        mvc.perform(get(ROOT + "products/export").requestAttr("actor", actor).param("masterStatus", "DRAFT"))
                .andExpect(status().isOk());
        verify(products).list(new ProductDirectory.ProductFilter(null, null, ProductDirectory.MasterStatus.DRAFT,
                null, null, 1, 100));
    }

    @Test
    void rejectsBadHeadersRequiredBlanksFormulasExtraColumnsExtraSheetsAndOversize() throws Exception {
        var columns = new ImportColumns(List.of("编码*", "姓名"));
        try (var book = new XSSFWorkbook()) {
            var sheet = book.createSheet();
            var title = sheet.createRow(0);
            title.createCell(0).setCellValue("错误");
            title.createCell(1).setCellValue("姓名");
            assertThatThrownBy(() -> WorkbookReader.read(columns, bytes(book))).hasMessageContaining("表头");
            title.getCell(0).setCellValue("编码*");
            assertThatThrownBy(() -> WorkbookReader.read(columns, bytes(book))).hasMessageContaining("没有可导入");
            var row = sheet.createRow(4);
            row.createCell(1).setCellValue("测试");
            assertThatThrownBy(() -> WorkbookReader.read(columns, bytes(book))).hasMessageContaining("第 5 行，编码");
            row.createCell(0).setCellFormula("1+2");
            assertThatThrownBy(() -> WorkbookReader.read(columns, bytes(book))).hasMessageContaining("公式");
            row.removeCell(row.getCell(0));
            row.createCell(0).setCellValue(123456789012345678d);
            assertThatThrownBy(() -> WorkbookReader.read(columns, bytes(book))).hasMessageContaining("第 5 行").hasMessageContaining("文本");
            row.removeCell(row.getCell(0));
            row.createCell(2).setCellValue("多余");
            assertThatThrownBy(() -> WorkbookReader.read(columns, bytes(book))).hasMessageContaining("增加列");
            sheet.createRow(501);
            assertThatThrownBy(() -> WorkbookReader.read(columns, bytes(book))).hasMessageContaining("500");
            book.createSheet();
            assertThatThrownBy(() -> WorkbookReader.read(columns, bytes(book))).hasMessageContaining("单个工作表");
        }
    }

    private static byte[] bytes(XSSFWorkbook book) throws Exception {
        var out = new ByteArrayOutputStream();
        book.write(out);
        return out.toByteArray();
    }

    @Test
    void customHeadersMustBeNamedAndCsvSafe() {
        assertThatThrownBy(() -> new ExportColumns<String>(List.of(column(" ", s -> s))))
                .isInstanceOf(IllegalArgumentException.class);
        var fields = new ExportColumns<String>(List.of(column("名称,简称", s -> s), column("=标题", s -> s)));
        assertThat(CsvExport.encode(fields, List.of())).asString()
                .startsWith("\uFEFF\"名称,简称\",\"'=标题\"");
    }

    @Test
    void exportPagesPreservePrecisionAndRejectTruncation() {
        var fields = new ExportColumns<BigDecimal>(List.of(column("金额", v -> v)));
        var lines = new ArrayList<String[]>();
        assertThat(fields.writePages(p -> PageResponse.of(List.of(new BigDecimal("1E+18")), 2, p, 1),
                2, lines::add)).isEqualTo(2);
        assertThat(lines.getFirst()).containsExactly("1000000000000000000");
        assertThatThrownBy(() -> fields.writePages(p -> PageResponse.of(List.of(), 3, p, 1), 2, lines::add))
                .isInstanceOf(BizException.class).hasMessageContaining("超过");
        assertThatThrownBy(() -> fields.writePages(p -> PageResponse.of(List.of(), 1, p, 1), 2, lines::add))
                .isInstanceOf(BizException.class).hasMessageContaining("变化");
    }

    @Test
    void usersCsvRemainsDefaultAndExcelFollowsUserListWithSameFilters() throws Exception {
        var users = mock(UserDirectory.class);
        var mvc = MockMvcBuilders.standaloneSetup(new AdminUserController(users, staff, dictionaries)).build();
        var item = mock(UserItem.class);
        when(item.status()).thenReturn(UserStatus.ACTIVE);
        when(item.displayName()).thenReturn("=测试,\"甲\"");
        when(item.createdAt()).thenReturn(LocalDateTime.parse("2026-11-30T17:30:00"));
        when(users.exportAll(any())).thenReturn(List.of(item));
        when(dictionaries.options(List.of("user_status"))).thenReturn(Map.of("user_status", List.of()));
        var actor = actor(Map.of("users", ALL, "users.export", ALL));
        var url = "/api/admin/v1/identity/users/export?keyword=A&status=ACTIVE";
        var csv = mvc.perform(get(url).requestAttr("actor", actor)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(csv).startsWith("\uFEFF用户编号").contains("\"'=测试,\"\"甲\"\"\"").contains("2026-12-01 01:30");
        var xlsx = mvc.perform(get(url + "&format=xlsx").requestAttr("actor", actor)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        try (var book = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
            var sheet = book.getSheetAt(0);
            assertThat(sheet.getRow(0).getLastCellNum()).isEqualTo((short) 11);
            assertThat(java.util.stream.IntStream.range(0, 11)
                    .mapToObj(i -> sheet.getRow(0).getCell(i).getStringCellValue()).toList())
                    .containsExactly("用户名字", "手机号", "浏览商品", "下单商品总数", "所属俱乐部", "已购金额",
                            "已购订单数", "账期订单数", "账期未付金额", "售后数量", "申请开票数量");
            assertThat(sheet.getRow(1).getCell(0).getCellType()).isEqualTo(CellType.STRING);
            assertThat(sheet.getRow(1).getCell(0).getStringCellValue()).contains("测试");
        }
        verify(users, org.mockito.Mockito.times(2)).exportAll(
                new UserDirectory.UserFilter("A", null, UserStatus.ACTIVE, null, null, 1, 5000));
    }
}
