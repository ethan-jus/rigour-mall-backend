package com.rigour.mall.web.admin.finance.ledger;

import com.rigour.mall.finance.api.ledger.LedgerStatus;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.usecase.finance.ledger.LedgerAttachment;
import com.rigour.mall.usecase.finance.ledger.LedgerCommands;
import com.rigour.mall.usecase.finance.ledger.LedgerConfirmation;
import com.rigour.mall.usecase.finance.ledger.LedgerDetail;
import com.rigour.mall.usecase.finance.ledger.LedgerEvidence;
import com.rigour.mall.usecase.finance.ledger.LedgerFilter;
import com.rigour.mall.usecase.finance.ledger.LedgerPage;
import com.rigour.mall.usecase.finance.ledger.LedgerQueries;
import com.rigour.mall.usecase.finance.ledger.LedgerResult;
import com.rigour.mall.usecase.finance.ledger.PayableRow;
import com.rigour.mall.usecase.finance.ledger.PaymentSupplement;
import com.rigour.mall.web.admin.ExcelExport;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** 供应商账款操作。写接口在应用层再次检查菜单、动作和当前单据状态。 */
@RestController
@ApiResponse(responseCode = "400", description = "字段、筛选或附件无效")
@ApiResponse(responseCode = "401", description = "登录会话无效")
@ApiResponse(responseCode = "403", description = "未授予对应业务权限")
@ApiResponse(responseCode = "404", description = "单据不存在或不在可见范围内")
@ApiResponse(responseCode = "409", description = "账款、版本或请求重放冲突")
@RequestMapping("/api/admin/v1/finance/payables")
@PreAuthorize("hasAuthority('payables')")
@Tag(name = "财务管理 · 供应商账款")
class PayableController {
    private final LedgerQueries queries;
    private final LedgerCommands commands;
    private final LedgerEvidence evidence;
    private final LedgerExports exports;

    PayableController(LedgerQueries queries, LedgerCommands commands, LedgerEvidence evidence, LedgerExports exports) {
        this.queries = queries;
        this.commands = commands;
        this.evidence = evidence;
        this.exports = exports;
    }

    @ApiResponse(responseCode = "200", description = "请求成功", useReturnTypeSchema = true)
    @Operation(operationId = "financePayableList", summary = "供应商应付账款列表",
            description = "按最近有效付款时间倒序，未付款用建账时间混排，同刻按主键倒序。卡片按全部筛选条件汇总所有匹配账款，各付款状态笔数仅忽略付款状态。每页 1 至 100 条。")
    @GetMapping
    LedgerPage<PayableRow> list(@Parameter(hidden = true) @RequestAttribute Actor actor,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) LedgerStatus status,
            @Parameter(description = "进项票状态，明确待开 PENDING 或已开 ISSUED。尚未上传且没有待开记录的账款仅在不限进项状态时返回。",
                    schema = @Schema(allowableValues = {"PENDING", "ISSUED"}))
            @RequestParam(required = false) String invoiceStatus,
            @RequestParam(required = false) String settlementMode,
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
        return queries.payables(actor, new LedgerFilter(keyword, status, null, settlementMode, invoiceStatus, page, size));
    }

    @ApiResponse(responseCode = "200", description = "请求成功", useReturnTypeSchema = true)
    @Operation(operationId = "financePayableDetail", summary = "供应商应付账款详情")
    @GetMapping("/{payableNo}")
    LedgerDetail<PayableRow> detail(@Parameter(hidden = true) @RequestAttribute Actor actor,
                                    @PathVariable String payableNo) {
        return queries.payable(actor, payableNo);
    }

    @ApiResponse(responseCode = "200", description = "下载成功",
            content = @Content(mediaType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", schema = @Schema(type = "string", format = "binary")))
    @Operation(operationId = "financePayableExport", summary = "供应商应付账款台账导出",
            description = "与列表使用相同筛选和付款、建账时间混排规则。")
    @GetMapping(value = "/export", produces = ExcelExport.MIME)
    @PreAuthorize("hasAuthority('payables') and hasAuthority('payables.export')")
    void export(@Parameter(hidden = true) @RequestAttribute Actor actor, HttpServletResponse response,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) LedgerStatus status,
            @Parameter(description = "进项票状态，明确待开 PENDING 或已开 ISSUED。尚未上传且没有待开记录的账款仅在不限进项状态时返回。",
                    schema = @Schema(allowableValues = {"PENDING", "ISSUED"}))
            @RequestParam(required = false) String invoiceStatus,
            @RequestParam(required = false) String settlementMode) throws IOException {
        exports.payables(actor, new LedgerFilter(keyword, status, null, settlementMode, invoiceStatus, 1, 100), response);
    }

    @ApiResponse(responseCode = "200", description = "请求成功", useReturnTypeSchema = true)
    @Operation(operationId = "financePayableAttachment", summary = "供应商付款凭证上传",
            description = "单张不超过 8 MiB，凭证限当前经办人和当前账款版本，30 分钟内提交。")
    @PostMapping(value = "/{payableNo}/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    LedgerAttachment upload(@Parameter(hidden = true) @RequestAttribute Actor actor, @PathVariable String payableNo,
                            @RequestPart("file") MultipartFile file) {
        return evidence.upload(actor, payableNo, true, file);
    }

    @ApiResponse(responseCode = "200", description = "请求成功", useReturnTypeSchema = true)
    @Operation(operationId = "financePayableConfirm", summary = "供应商付款登记",
            description = "按银行流水登记实际付款，支持部分支付，禁止超过余额。")
    @PostMapping("/{payableNo}/confirm")
    @PreAuthorize("hasAuthority('payables') and hasAuthority('payables.confirm')")
    LedgerResult confirm(@Parameter(hidden = true) @RequestAttribute Actor actor, @PathVariable String payableNo,
                         @RequestHeader("Idempotency-Key") String key, @RequestBody LedgerConfirmation input) {
        return commands.pay(actor, key, payableNo, input);
    }

    @ApiResponse(responseCode = "200", description = "请求成功", useReturnTypeSchema = true)
    @Operation(operationId = "financePayableSupplement", summary = "供应商付款凭证补传",
            description = "本次只追加图片，不重复登记付款。仅已结清的供应商账款可补传付款凭证。")
    @PostMapping("/{payableNo}/vouchers")
    @PreAuthorize("hasAuthority('payables') and hasAuthority('payables.supplement')")
    LedgerResult supplement(@Parameter(hidden = true) @RequestAttribute Actor actor, @PathVariable String payableNo,
                            @RequestHeader("Idempotency-Key") String key, @RequestBody PaymentSupplement input) {
        return commands.supplement(actor, key, payableNo, input);
    }
}
