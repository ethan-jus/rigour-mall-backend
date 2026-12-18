package com.rigour.mall.web.admin.masterdata;

import static com.rigour.mall.identity.api.StaffPlatform.Scope.ALL;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rigour.mall.config.GlobalExceptionHandler;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.tabular.ImportColumns.Row;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.supply.api.SupplierDirectory;
import com.rigour.mall.supply.api.SupplierDirectory.ImportTarget;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import com.rigour.mall.usecase.masterdata.WorkbookImports;
import com.rigour.mall.web.admin.masterdata.SupplierWorkbookController.Duplicate;
import com.rigour.mall.web.admin.masterdata.SupplierWorkbookController.Mode;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class SupplierWorkbookTest {
    private final StaffPlatform staff = mock(StaffPlatform.class);
    private final SupplierDirectory directory = mock(SupplierDirectory.class);
    private final WorkbookImports imports = mock(WorkbookImports.class);
    private final SupplierWorkbookController controller = new SupplierWorkbookController(imports, staff, directory, mock(SystemDictionaries.class));
    private final ImportTarget target = new ImportTarget(42, "91310000000000000X", 7);
    private final MockMultipartFile file = new MockMultipartFile("file", "供应商.csv", "text/csv", """
            供应商全称*,供应商简称*,统一社会信用代码*,注册地址
            原名称,甲,91310000000000000x,原地址
            新名称,新甲,91310000000000000X,新地址
            新公司,乙,913100000000000002,
            """.getBytes(StandardCharsets.UTF_8));

    private Actor actor(boolean edit) {
        return new Actor(new StaffPlatform.Access(9, "test", "测试", 1, false, List.of(), Set.of(), Set.of(),
                Map.of("suppliers", ALL, "suppliers.create", ALL, "suppliers.import", ALL,
                        "suppliers.edit", edit ? ALL : StaffPlatform.Scope.UNIT)), "");
    }

    private void prepare() {
        when(directory.importTargets(List.of(target.creditCode(), "913100000000000002"))).thenReturn(List.of(target));
        when(imports.save(any(), anyString(), any(), anyList(), any())).thenAnswer(invocation -> {
            List<Row> rows = invocation.getArgument(3);
            Consumer<Row> writer = invocation.getArgument(4);
            rows.forEach(writer);
            return rows.size();
        });
    }

    @Test
    void overwriteRequiresGlobalEditAndMatchingOptions() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new GlobalExceptionHandler(staff)).build();
        mvc.perform(multipart("/api/admin/v1/master-data/suppliers/import").file(file).requestAttr("actor", actor(false))
                .param("mode", "UPSERT").param("duplicate", "OVERWRITE")).andExpect(status().isForbidden());
        assertThatThrownBy(() -> controller.uploadWithOptions(actor(true), file, Mode.CREATE, Duplicate.OVERWRITE))
                .isInstanceOf(BizException.class);
        verifyNoInteractions(directory, imports);
    }

    @Test
    void skipCountsBothExistingAndRepeatedRows() throws Exception {
        prepare();
        var report = controller.uploadWithOptions(actor(false), file, Mode.CREATE, Duplicate.SKIP);
        assertThat(report).isEqualTo(new SupplierWorkbookController.Report(1, 0, 2));
        verify(directory).create(argThat(c -> c.name().equals("新公司") && !c.enabled()
                && c.cooperationStatus() == SupplierDirectory.CooperationStatus.PENDING_REVIEW), eq(9L));
        verify(directory, never()).updateImportedBasics(any(), any(), any(), any(), anyLong());
    }

    @Test
    void overwriteUsesLastRowAndNarrowWrite() throws Exception {
        prepare();
        var mvc = MockMvcBuilders.standaloneSetup(controller).build();
        var result = mvc.perform(multipart("/api/admin/v1/master-data/suppliers/import").file(file).requestAttr("actor", actor(true))
                .param("mode", "UPSERT").param("duplicate", "OVERWRITE")).andExpect(status().isOk()).andReturn();
        assertThat(result.getResponse().getContentAsString()).contains("\"created\":1", "\"updated\":1", "\"skipped\":1");
        verify(directory).updateImportedBasics(target, "新名称", "新甲", "新地址", 9);
        verify(directory, never()).update(anyLong(), anyLong(), any(), anyLong());
    }

    @Test
    void ambiguousIdentityIsNeverOverwritten() {
        when(directory.importTargets(anyList())).thenReturn(List.of(target, new ImportTarget(44, target.creditCode(), 9)));
        assertThatThrownBy(() -> controller.uploadWithOptions(actor(true), file, Mode.UPSERT, Duplicate.OVERWRITE))
                .isInstanceOf(BizException.class).hasMessageContaining("多家");
        verifyNoInteractions(imports);
    }
}
