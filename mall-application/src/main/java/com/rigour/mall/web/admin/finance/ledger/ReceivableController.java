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
import com.rigour.mall.usecase.finance.ledger.ReceivableRow;
import com.rigour.mall.usecase.finance.ledger.ReceivableBatch;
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

/** 订单账款操作。写接口在应用层再次检查菜单、动作和当前单据状态。 */
@RestController
@ApiResponse(responseCode = "400", description = "字段、筛选或附件无效")
@ApiResponse(responseCode = "401", description = "登录会话无效")
@ApiResponse(responseCode = "403", description = "未授予对应业务权限")
@ApiResponse(responseCode = "404", description = "单据不存在或不在可见范围内")
@ApiResponse(responseCode = "409", description = "账款、版本或请求重放冲突")
@RequestMapping("/api/admin/v1/finance/receivables")
@PreAuthorize("hasAuthority('receivables')")
@Tag(name = "财务管理 · 订单账款")
class ReceivableController {
    private final LedgerQueries queries;
    private final LedgerCommands commands;
    private final LedgerEvidence evidence;
    private final LedgerExports exports;

    ReceivableController(LedgerQueries queries, LedgerCommands commands, LedgerEvidence evidence, LedgerExports exports) {
        this.queries = queries;
        this.commands = commands;
        this.evidence = evidence;
        this.exports = exports;
    }

    @ApiResponse(responseCode = "200", description = "请求成功", useReturnTypeSchema = true)
    @Operation(operationId = "financeReceivableList", summary = "订单应收账款列表",
            description = "卡片按全部筛选条件汇总所有匹配账款，各收款状态笔数仅忽略收款状态。每页 1 至 100 条。按最近有效收款确认时间倒序，未付款按账款创建时间参与排序，同刻按账款主键倒序。confirmBlockReason 说明当前账款的收款限制，操作权限另行校验。")
    @GetMapping
    LedgerPage<ReceivableRow> list(@Parameter(hidden = true) @RequestAttribute Actor actor,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) LedgerStatus status,
            @RequestParam(required = false) String payMode,
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
        return queries.receivables(actor, new LedgerFilter(keyword, status, payMode, null, null, page, size));
    }

    @ApiResponse(responseCode = "200", description = "请求成功", useReturnTypeSchema = true)
    @Operation(operationId = "financeReceivableDetail", summary = "订单应收账款详情")
    @GetMapping("/{receivableNo}")
    LedgerDetail<ReceivableRow> detail(@Parameter(hidden = true) @RequestAttribute Actor actor,
                                    @PathVariable String receivableNo) {
        return queries.receivable(actor, receivableNo);
    }

    @ApiResponse(responseCode = "200", description = "下载成功",
            content = @Content(mediaType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", schema = @Schema(type = "string", format = "binary")))
    @Operation(operationId = "financeReceivableExport", summary = "订单应收账款台账导出",
            description = "按列表的相同筛选条件和顺序导出全部匹配账款。")
    @GetMapping(value = "/export", produces = ExcelExport.MIME)
    @PreAuthorize("hasAuthority('receivables') and hasAuthority('receivables.export')")
    void export(@Parameter(hidden = true) @RequestAttribute Actor actor, HttpServletResponse response,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) LedgerStatus status,
            @RequestParam(required = false) String payMode) throws IOException {
        exports.receivables(actor, new LedgerFilter(keyword, status, payMode, null, null, 1, 100), response);
    }

    @ApiResponse(responseCode = "200", description = "请求成功", useReturnTypeSchema = true)
    @Operation(operationId = "financeReceivableAttachment", summary = "订单收款凭证上传",
            description = "退货在办时暂停上传。单张不超过 8 MiB，凭证限当前经办人和当前账款版本，30 分钟内提交。")
    @PostMapping(value = "/{receivableNo}/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    LedgerAttachment upload(@Parameter(hidden = true) @RequestAttribute Actor actor, @PathVariable String receivableNo,
                            @RequestPart("file") MultipartFile file) {
        return evidence.upload(actor, receivableNo, false, file);
    }

    @ApiResponse(responseCode = "200", description = "请求成功", useReturnTypeSchema = true)
    @Operation(operationId = "financeReceivableConfirm", summary = "账期订单全额收款确认",
            description = "核对渠道流水，账期单全额收款。退货从待审核起暂停核销，等额换货不受影响。只做财务核销，不生成渠道支付。")
    @PostMapping("/{receivableNo}/confirm")
    @PreAuthorize("hasAuthority('receivables') and hasAuthority('receivables.confirm')")
    LedgerResult confirm(@Parameter(hidden = true) @RequestAttribute Actor actor, @PathVariable String receivableNo,
                         @RequestHeader("Idempotency-Key") String key, @RequestBody LedgerConfirmation input) {
        return commands.receive(actor, key, receivableNo, input);
    }

    @ApiResponse(responseCode = "200", description = "请求成功", useReturnTypeSchema = true)
    @Operation(operationId = "financeReceivableBatchConfirm", summary = "账期订单批量全额收款确认",
            description = "每批最多 100 笔。提交时逐单复核在办退货和可收金额，任一笔核验失败全部回滚。")
    @PostMapping("/batch-confirm")
    @PreAuthorize("hasAuthority('receivables') and hasAuthority('receivables.batchConfirm')")
    LedgerResult batch(@Parameter(hidden = true) @RequestAttribute Actor actor,
                       @RequestHeader("Idempotency-Key") String key, @RequestBody ReceivableBatch input) {
        return commands.batch(actor, key, input);
    }
}
