package com.rigour.mall.web.admin.catalog;

import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.usecase.catalog.ListingExports;
import com.rigour.mall.usecase.catalog.ManageListings;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "后台在售商品")
@RestController
@RequestMapping("/api/admin/v1/catalog/listings")
@PreAuthorize("hasAuthority('onSale') and hasAuthority('onSale.export')")
public class AdminListingExportController {
    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");

    private final ListingExports exports;
    private final ManageListings manage;

    AdminListingExportController(ListingExports exports, ManageListings manage) {
        this.exports = exports;
        this.manage = manage;
    }

    @Operation(operationId = "catalogAdminExportListings", summary = "在售商品台账导出",
            description = "按在售记录创建时间、主键倒序导出当前小程序渠道的全部未删除货架。不使用页面筛选。"
                    + "最后两列为商品状态、发布状态，取各自的在售商品字典名称。多规格回导请在商品名称列填写 SKU 编码。")
    @ApiResponse(responseCode = "200", description = "Excel 工作簿", headers = {
            @Header(name = "Content-Disposition", description = "UTF-8 附件名，日期按北京时间计算"),
            @Header(name = "X-Export-Count", description = "工作簿中不含表头的数据行数",
                    schema = @Schema(type = "integer", format = "int64")),
            @Header(name = "X-Trace-Id", description = "可用于定位服务端日志的请求追踪 ID")
    }, content = @Content(mediaType = XLSX, schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "401", description = "未登录或凭据失效")
    @ApiResponse(responseCode = "403", description = "缺少在售商品全局数据范围权限")
    @ApiResponse(responseCode = "409", description = "导出期间清单发生变化，请重新导出",
            content = @Content(mediaType = "application/problem+json"))
    @GetMapping(path = "/export", produces = XLSX)
    void export(@RequestAttribute Actor actor, HttpServletResponse response) throws IOException {
        try (var file = exports.prepare(manage.actions(actor))) {
            String filename = "在售商品-" + LocalDate.now(BUSINESS_ZONE) + ".xlsx";
            var disposition = ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build();
            response.setContentType(XLSX);
            response.setHeader(HttpHeaders.CONTENT_DISPOSITION, disposition.toString());
            response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
            response.setHeader("X-Export-Count", Long.toString(file.rowCount()));
            file.writeTo(response.getOutputStream());
        }
    }
}
