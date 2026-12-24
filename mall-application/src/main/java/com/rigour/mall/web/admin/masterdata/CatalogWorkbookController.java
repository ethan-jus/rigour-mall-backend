package com.rigour.mall.web.admin.masterdata;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.tabular.ImportColumns.Row;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.usecase.masterdata.WorkbookImports;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import java.io.IOException;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;

/** 品类与商品的批量新增。过滤重复行后，剩余行仍在同一事务内写入。 */
public abstract class CatalogWorkbookController<T, F> extends MasterWorkbookController<T, F> {
    protected CatalogWorkbookController(String module, String type, List<String> headers,
            WorkbookImports imports, StaffPlatform staff) {
        super(module, type, headers, imports, staff);
    }

    @Schema(name = "CatalogImportReport")
    public record Report(int created, int skipped) {}

    protected abstract List<Row> newRows(List<Row> rows);

    @Override
    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE, params = {"!mode", "!duplicate"})
    public Result upload(@RequestAttribute Actor actor, @RequestParam("file") MultipartFile file) throws IOException {
        return new Result(uploadWithOptions(actor, file, "CREATE", "SKIP").created());
    }

    @Operation(summary = "按模板批量新增草稿，跳过重复记录")
    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE, params = {"mode", "duplicate"})
    public Report uploadWithOptions(@RequestAttribute Actor actor, @RequestParam("file") MultipartFile file,
            @RequestParam String mode, @RequestParam String duplicate) throws IOException {
        authorize(actor, "import");
        if (!"CREATE".equals(mode) || !"SKIP".equals(duplicate)) {
            throw BizException.badRequest("当前仅支持新增并跳过重复数据");
        }
        var batch = ClubImportReader.read(columns, file);
        var rows = newRows(batch.rows());
        int count = rows.isEmpty() ? 0 : imports.save(actor, type, batch.bytes(), rows, importer(actor.access().id()));
        return new Report(count, batch.rows().size() - rows.size());
    }
}
