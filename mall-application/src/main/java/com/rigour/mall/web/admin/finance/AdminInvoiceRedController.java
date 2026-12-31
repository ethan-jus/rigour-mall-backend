package com.rigour.mall.web.admin.finance;

import com.rigour.mall.usecase.finance.InvoiceRedActions;
import com.rigour.mall.usecase.finance.InvoiceRedView;
import com.rigour.mall.finance.api.invoice.InvoiceMutation;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.usecase.finance.FinanceFiles;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.http.ContentDisposition;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** 财务开票台账。列表和明细分别按请求的阶段与实际单据的阶段授权。 */
@RestController
@ApiResponse(responseCode = "400", description = "字段、筛选或附件无效")
@ApiResponse(responseCode = "401", description = "登录会话无效")
@ApiResponse(responseCode = "403", description = "未授予对应业务权限")
@ApiResponse(responseCode = "404", description = "单据不存在或不在可见范围内")
@Tag(name = "财务发票管理")
@RequestMapping("/api/admin/v1/finance/invoices")
@PreAuthorize("hasAuthority('invoiceDone')")
public class AdminInvoiceRedController {
    private final InvoiceRedActions actions;
    private final FinanceFiles files;

    AdminInvoiceRedController(InvoiceRedActions actions, FinanceFiles files) {
        this.actions = actions;
        this.files = files;
    }

    @GetMapping("/reversals")
    @ApiResponse(responseCode = "409", description = "账款、版本或请求重放冲突")
    @ApiResponse(responseCode = "200", description = "按登记时间倒序，每页 20 条", useReturnTypeSchema = true)
    @Operation(operationId = "financeReversalHistory", summary = "查询商户销项红冲及重开记录",
            description = "按订单号、原申请号、新申请号或票面号码精确查询。原票和红票原件另行鉴权。")
    public List<InvoiceRedView> history(@Parameter(hidden = true) @RequestAttribute Actor actor,
            @Parameter(description = "完整业务单号或票面号码") @RequestParam(required = false) String keyword,
            @Parameter(description = "页码，从 1 开始") @RequestParam(defaultValue = "1") int page,
            HttpServletResponse response) {
        response.setHeader("Cache-Control", "private, no-store");
        return actions.history(actor, keyword, page);
    }

    @PostMapping(value = "/{requestNo}/reversals", consumes = "multipart/form-data")
    @ApiResponse(responseCode = "409", description = "账款、版本或请求重放冲突")
    @ApiResponse(responseCode = "200", description = "登记成功，返回原申请号", useReturnTypeSchema = true)
    @Operation(operationId = "financeRegisterReversal", summary = "登记线下红字发票及原件",
            description = "商户销项票支持分次红冲，累计金额不得超过原票金额。本操作不调用税务系统。")
    public InvoiceMutation register(@Parameter(hidden = true) @RequestAttribute Actor actor,
            @Parameter(description = "原申请号") @PathVariable String requestNo,
            @Parameter(description = "本次登记的幂等键") @RequestHeader("Idempotency-Key") String key,
            @Parameter(description = "原申请版本") @RequestParam long version,
            @Parameter(description = "原蓝票号码") @RequestParam String printedNo,
            @Parameter(description = "红字发票号码") @RequestParam String invoiceNo,
            @Parameter(description = "本次红冲金额，元，正数，最多两位小数") @RequestParam String amount,
            @Parameter(description = "红冲原因") @RequestParam String reason,
            @Parameter(description = "红票日期，yyyy-MM-dd") @RequestParam String issuedAt,
            @Parameter(description = "红票原件") @RequestParam MultipartFile file) {
        return actions.register(actor, requestNo, key, version, printedNo, invoiceNo, reason, amount, issuedAt, file);
    }

    @PostMapping("/reversals/{redNo}/reopen")
    @ApiResponse(responseCode = "200", description = "返回同一回执唯一关联的重开申请号", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "409", description = "回执、撤销版本、关联单据或可开净额已变化，请刷新红冲记录")
    @Operation(operationId = "financeReopenInvoice", summary = "全额红冲后按订单净额重开",
            description = "仅限最后一张全冲红票。首次不传恢复参数，重放只返回原关联申请号。"
                    + "财务恢复已撤销的重开申请时须同时提交三个恢复参数，复核净额后同号转待开。")
    public InvoiceMutation reopen(@Parameter(hidden = true) @RequestAttribute Actor actor,
            @Parameter(description = "红票业务编号") @PathVariable String redNo,
            @Parameter(description = "恢复时填写已撤销的重开申请号") @RequestParam(required = false) String restoreRequestNo,
            @Parameter(description = "恢复时填写已撤销申请的当前版本") @RequestParam(required = false) Long restoreVersion,
            @Parameter(description = "恢复时确认的可开净额，元，正数且最多两位小数") @RequestParam(required = false) String restoreAmount) {
        return actions.reopen(actor, redNo, restoreRequestNo, restoreVersion, restoreAmount);
    }

    @GetMapping("/reversals/{redNo}/file")
    @ApiResponse(responseCode = "409", description = "账款、版本或请求重放冲突")
    @ApiResponse(responseCode = "200", description = "历史原件",
            content = @Content(mediaType = "application/octet-stream", schema = @Schema(type = "string", format = "binary")))
    @Operation(operationId = "financeReversalFile", summary = "下载红票或原蓝票历史原件",
            description = "仅限已开票列表有原件权限的财务人员使用。")
    public void file(@Parameter(hidden = true) @RequestAttribute Actor actor,
            @Parameter(description = "红票业务编号") @PathVariable String redNo,
            @Parameter(description = "是否下载原蓝票") @RequestParam(defaultValue = "false") boolean original,
            HttpServletResponse response) throws IOException {
        var file = actions.file(actor, redNo, original);
        response.setHeader("Cache-Control", "private, no-store");
        response.setHeader("Content-Disposition", ContentDisposition.attachment()
                .filename(file.fileName(), StandardCharsets.UTF_8).build().toString());
        response.setContentType("application/octet-stream");
        files.download(file.fileRef(), response.getOutputStream());
    }
}
