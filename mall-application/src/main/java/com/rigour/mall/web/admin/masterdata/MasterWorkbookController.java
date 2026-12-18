package com.rigour.mall.web.admin.masterdata;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.foundation.tabular.ExportColumns;
import com.rigour.mall.foundation.tabular.ImportColumns;
import com.rigour.mall.foundation.tabular.ImportColumns.Row;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.identity.api.StaffPlatform.Scope;
import com.rigour.mall.usecase.masterdata.WorkbookImports;
import com.rigour.mall.web.admin.ExcelExport;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;

/** 仅用于全局范围主档。子类固定模块和字段，业务查询与保存仍走对应领域的公开接口。 */
@PreAuthorize("isAuthenticated()")
public abstract class MasterWorkbookController<T, F> {
    public record Result(@Schema(description = "整批成功新增的记录数") int created) {}

    private final String module;
    protected final String type;
    protected final ImportColumns columns;
    protected final WorkbookImports imports;
    private final StaffPlatform staff;

    protected MasterWorkbookController(String module, String type, List<String> headers,
            WorkbookImports imports, StaffPlatform staff) {
        this.module = module;
        this.type = type;
        this.columns = new ImportColumns(headers);
        this.imports = imports;
        this.staff = staff;
    }

    protected abstract Consumer<Row> importer(long operator);

    protected abstract ExportColumns<T> exportColumns();

    /** 商品库存列按当前操作人的仓库范围取值。 */
    protected ExportColumns<T> exportColumns(Actor actor) {
        return exportColumns();
    }

    protected abstract PageResponse<T> page(F filters, int page, int size);

    protected final void authorize(Actor actor, String action) {
        // 主档无部门过滤能力，不能把局部授权提升为全量导出或导入。
        var permissions = actor.access().permissions();
        if (permissions.get(module) != Scope.ALL || permissions.get(module + "." + action) != Scope.ALL
                || ("import".equals(action) && permissions.get(module + ".create") != Scope.ALL)) {
            throw BizException.forbidden("没有该主档的批量操作权限");
        }
    }

    @Operation(summary = "下载空白主档模板，星号列必填")
    @ApiResponse(responseCode = "200", description = "下载 XLSX 文件",
            content = @Content(mediaType = ExcelExport.MIME, schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "403", description = "缺少页面、新增或导入权限")
    @GetMapping(value = "/template", produces = ExcelExport.MIME)
    public void template(@Parameter(hidden = true) @RequestAttribute Actor actor, HttpServletResponse response)
            throws IOException {
        authorize(actor, "import");
        try (var book = new ExcelExport(columns.headers().toArray(String[]::new))) {
            for (int i = 0; i < columns.headers().size(); i++) {
                book.textColumn(i);
            }
            book.write(response, module + "-template.xlsx");
        }
    }

    @Operation(summary = "按模板批量新增", description = "单表 XLSX，最多 500 行、2 MiB。按业务类型与文件摘要防重，任一行失败整批回滚。")
    @ApiResponse(responseCode = "200", description = "全部成功，返回新增条数")
    @ApiResponse(responseCode = "400", description = "文件格式、表头或数据错误")
    @ApiResponse(responseCode = "403", description = "缺少页面、新增或导入权限")
    @ApiResponse(responseCode = "409", description = "重复文件或业务冲突")
    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result upload(@Parameter(hidden = true) @RequestAttribute Actor actor,
            @Valid @RequestParam("file") MultipartFile file) throws IOException {
        authorize(actor, "import");
        if (file.isEmpty() || file.getSize() > 2 * 1024 * 1024 || file.getOriginalFilename() == null
                || !file.getOriginalFilename().toLowerCase(Locale.ROOT).endsWith(".xlsx")) {
            throw BizException.badRequest("请选择不超过 2 MB 的 xlsx 模板文件");
        }
        byte[] bytes = file.getBytes();
        var rows = WorkbookReader.read(columns, bytes);
        return new Result(imports.save(actor, type, bytes, rows, importer(actor.access().id())));
    }

    @Operation(summary = "按列表筛选导出主档，最多 5 万条")
    @ApiResponse(responseCode = "200", description = "下载 XLSX 文件",
            content = @Content(mediaType = ExcelExport.MIME, schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "400", description = "超过导出上限")
    @ApiResponse(responseCode = "403", description = "缺少页面或导出权限")
    @ApiResponse(responseCode = "409", description = "导出期间数据量变化")
    @GetMapping(value = "/export", produces = ExcelExport.MIME)
    public void export(@Parameter(hidden = true) @RequestAttribute Actor actor,
            @ParameterObject @Valid @ModelAttribute F filters, HttpServletResponse response) throws IOException {
        authorize(actor, "export");
        var fields = exportColumns(actor);
        // 写出不占用数据库事务，校验完成后才发送文件，成功后单独记审计。
        try (var book = new ExcelExport(fields.headers())) {
            long count = fields.writePages(p -> page(filters, p, 100), 50000, book::row);
            book.write(response, module + ".xlsx");
            staff.record(actor, "主档管理", "导出列表", module + " · " + count + " 条", true);
        }
    }
}
