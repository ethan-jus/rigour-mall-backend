package com.rigour.mall.web.mini.finance;

import com.rigour.mall.config.MiniBuyerPrincipal;
import com.rigour.mall.finance.api.InvoiceStatus;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.usecase.finance.FinanceFiles;
import com.rigour.mall.usecase.finance.MiniInvoiceDetail;
import com.rigour.mall.usecase.finance.MiniInvoiceQueries;
import com.rigour.mall.usecase.finance.MiniInvoiceSummary;
import com.rigour.mall.usecase.finance.MiniInvoiceCandidate;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ContentDisposition;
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
    @Operation(operationId = "miniInvoices", summary = "会员开票记录列表")
    public PageResponse<MiniInvoiceSummary> page(
            @Parameter(hidden = true) @AuthenticationPrincipal MiniBuyerPrincipal buyer,
            @Parameter(description = "不传查全部有效申请。", schema = @Schema(allowableValues = {"PENDING", "ISSUED"}))
            @RequestParam(required = false) InvoiceStatus status,
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size,
            HttpServletResponse response) {
        response.setHeader("Cache-Control", "private, no-store");
        return queries.page(buyer.userId(), status, page, size);
    }

    @GetMapping("/candidates")
    @Operation(operationId = "miniInvoiceCandidates", summary = "本人待申请开票订单与可开净额")
    @ApiResponse(responseCode = "200", description = "按下单时间倒序返回本人可开票订单", useReturnTypeSchema = true)
    public PageResponse<MiniInvoiceCandidate> candidates(
            @Parameter(hidden = true) @AuthenticationPrincipal MiniBuyerPrincipal buyer,
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size,
            HttpServletResponse response) {
        response.setHeader("Cache-Control", "private, no-store");
        return queries.candidates(buyer.userId(), page, size);
    }

    @GetMapping("/{requestNo}")
    @ApiResponse(responseCode = "200", description = "请求成功", useReturnTypeSchema = true)
    @Operation(operationId = "miniInvoiceDetail", summary = "会员开票申请详情")
    public MiniInvoiceDetail detail(@Parameter(hidden = true) @AuthenticationPrincipal MiniBuyerPrincipal buyer,
                                    @PathVariable String requestNo, HttpServletResponse response) {
        response.setHeader("Cache-Control", "private, no-store");
        return queries.detail(buyer.userId(), requestNo);
    }

    @GetMapping("/{requestNo}/original")
    @Operation(operationId = "miniInvoiceOriginal", summary = "会员发票原件下载")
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
        return MiniInvoiceDetail.contentTypeOf(fileName);
    }
}
