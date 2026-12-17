package com.rigour.mall.web.mini.finance;

import com.rigour.mall.config.MiniBuyerPrincipal;
import com.rigour.mall.finance.api.InvoiceStatus;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.usecase.finance.FinanceFiles;
import com.rigour.mall.usecase.finance.MiniInvoiceDetail;
import com.rigour.mall.usecase.finance.MiniInvoiceQueries;
import com.rigour.mall.usecase.finance.MiniInvoiceSummary;
import com.rigour.mall.usecase.media.UploadType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ContentDisposition;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 小程序本人开票查询。仅提供当前原件下载，不开放按版本下载及私桶直链。 */
@RestController
@RequestMapping("/api/mini/v1/finance/invoices")
@Tag(name = "小程序开票申请")
@SecurityRequirement(name = "miniBearer")
@ApiResponse(responseCode = "400", description = "状态或分页参数无效")
@ApiResponse(responseCode = "401", description = "小程序会员会话无效")
@ApiResponse(responseCode = "403", description = "当前会员已不可用")
@ApiResponse(responseCode = "404", description = "无权查看、申请无效或原件尚未提供")
public class MiniInvoiceQueryController {
    private static final Logger LOG = LoggerFactory.getLogger(MiniInvoiceQueryController.class);
    private final MiniInvoiceQueries queries;
    private final FinanceFiles files;

    MiniInvoiceQueryController(MiniInvoiceQueries queries, FinanceFiles files) {
        this.queries = queries;
        this.files = files;
    }

    @GetMapping
    @ApiResponse(responseCode = "200", description = "请求成功", useReturnTypeSchema = true)
    @Operation(operationId = "miniInvoices", summary = "分页查询本人的有效开票记录")
    public PageResponse<MiniInvoiceSummary> page(
            @Parameter(hidden = true) @AuthenticationPrincipal MiniBuyerPrincipal buyer,
            @Parameter(description = "不传查全部有效申请。", schema = @Schema(allowableValues = {"PENDING", "ISSUED"}))
            @RequestParam(required = false) InvoiceStatus status,
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size,
            HttpServletResponse response) {
        response.setHeader("Cache-Control", "private, no-store");
        return queries.page(buyer.userId(), status, page, size);
    }

    @GetMapping("/{requestNo}")
    @ApiResponse(responseCode = "200", description = "请求成功", useReturnTypeSchema = true)
    @Operation(operationId = "miniInvoiceDetail", summary = "查看本人开票进度、关联订单及当前原件信息")
    public MiniInvoiceDetail detail(@Parameter(hidden = true) @AuthenticationPrincipal MiniBuyerPrincipal buyer,
                                    @PathVariable String requestNo, HttpServletResponse response) {
        response.setHeader("Cache-Control", "private, no-store");
        return queries.detail(buyer.userId(), requestNo);
    }

    @GetMapping("/{requestNo}/original")
    @Operation(operationId = "miniInvoiceOriginal", summary = "下载本人已开票的当前原件")
    @ApiResponse(responseCode = "200", description = "当前发票图片或 PDF 原件",
            content = @Content(mediaType = "application/octet-stream", schema = @Schema(type = "string", format = "binary")))
    public void original(@Parameter(hidden = true) @AuthenticationPrincipal MiniBuyerPrincipal buyer,
                         @PathVariable String requestNo, HttpServletResponse response) throws IOException {
        var file = queries.original(buyer.userId(), requestNo);
        response.setHeader("Cache-Control", "private, no-store");
        response.setHeader("Content-Disposition", ContentDisposition.attachment()
                .filename(file.fileName(), StandardCharsets.UTF_8).build().toString());
        response.setContentType(contentType(file.fileName()));
        files.download(file.fileRef(), response.getOutputStream());
        LOG.info("小程序下载发票原件 用户={} 申请={} 结果=已返回当前原件", buyer.userId(), file.requestNo());
    }

    /** 财务上传已校验扩展名与真实格式。未知历史格式仅允许二进制下载。 */
    static String contentType(String fileName) {
        var lower = fileName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".jpeg")) {
            return UploadType.JPEG.contentType();
        }
        for (var type : UploadType.values()) {
            if (lower.endsWith("." + type.extension())) {
                return type.contentType();
            }
        }
        return MediaType.APPLICATION_OCTET_STREAM_VALUE;
    }
}
