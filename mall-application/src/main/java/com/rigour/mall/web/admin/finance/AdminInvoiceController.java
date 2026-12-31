package com.rigour.mall.web.admin.finance;

import com.rigour.mall.finance.api.InvoiceStatus;
import com.rigour.mall.finance.api.invoice.InvoiceMutation;
import com.rigour.mall.finance.api.invoice.InvoiceProfile;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.usecase.dictionary.DictOption;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import com.rigour.mall.usecase.finance.FinanceFiles;
import com.rigour.mall.usecase.finance.InvoiceCommands;
import com.rigour.mall.usecase.finance.InvoicePage;
import com.rigour.mall.usecase.finance.InvoiceQueries;
import com.rigour.mall.usecase.finance.InvoiceView;
import com.rigour.mall.usecase.finance.TaxRateCount;
import com.rigour.mall.web.admin.ExcelExport;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.http.ContentDisposition;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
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
@ApiResponse(responseCode = "409", description = "账款、版本或请求重放冲突")
@Tag(name = "财务发票管理")
@RequestMapping("/api/admin/v1/finance/invoices")
@PreAuthorize("hasAnyAuthority('invoicePending','invoiceDone')")
public class AdminInvoiceController {
    private static final String KEYWORD_SCOPE =
            "发票抬头、申请单号、关联订单号、应付单号或当前票面号码。待开进项也可匹配供应商简称。不匹配申请方编码。";
    private final InvoiceQueries queries;
    private final InvoiceCommands commands;
    private final FinanceFiles files;
    private final SystemDictionaries dictionaries;

    AdminInvoiceController(InvoiceQueries queries, InvoiceCommands commands, FinanceFiles files,
                           SystemDictionaries dictionaries) {
        this.queries = queries;
        this.commands = commands;
        this.files = files;
        this.dictionaries = dictionaries;
    }

    @GetMapping
    @ApiResponse(responseCode = "200", description = "请求成功", useReturnTypeSchema = true)
    @Operation(operationId = "financeInvoices", summary = "进销项发票列表",
            description = "待开按进入待开时间，已开按首次登记时间，商户与供应商合并倒排。时间未知置后，同刻按主键、业务类型倒序。")
    public InvoicePage list(@Parameter(hidden = true) @RequestAttribute Actor actor,
            @Parameter(description = "待开票或已开票。", schema = @Schema(implementation = String.class, allowableValues = {"PENDING", "ISSUED"}))
            @RequestParam InvoiceStatus status,
            @Parameter(description = KEYWORD_SCOPE) @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String businessType,
                            @RequestParam(required = false) String invoiceType, @RequestParam(defaultValue = "1") int page,
                            @RequestParam(defaultValue = "20") int size) {
        return queries.page(actor, status, keyword, businessType, invoiceType, page, size);
    }

    @GetMapping("/{requestNo}")
    @ApiResponse(responseCode = "200", description = "请求成功", useReturnTypeSchema = true)
    @Operation(operationId = "financeInvoiceDetail", summary = "进销项发票详情")
    public InvoiceView detail(@Parameter(hidden = true) @RequestAttribute Actor actor, @PathVariable String requestNo, HttpServletResponse response) {
        response.setHeader("Cache-Control", "private, no-store");
        return queries.detail(actor, requestNo);
    }

    @GetMapping("/{requestNo}/files/{versionNo}")
    @ApiResponse(responseCode = "200", description = "下载成功",
            content = @Content(mediaType = "application/octet-stream", schema = @Schema(type = "string", format = "binary")))
    @Operation(operationId = "financeInvoiceOriginal", summary = "发票历史原件下载")
    public void file(@Parameter(hidden = true) @RequestAttribute Actor actor, @PathVariable String requestNo, @PathVariable int versionNo,
                     HttpServletResponse response) throws IOException {
        var file = queries.original(actor, requestNo, versionNo);
        response.setHeader("Cache-Control", "private, no-store");
        response.setHeader("Content-Disposition", ContentDisposition.attachment()
                .filename(file.fileName(), StandardCharsets.UTF_8).build().toString());
        String key = file.fileRef();
        response.setContentType(key.contains(".png\"") ? "image/png" : key.contains(".jpg\"") ? "image/jpeg"
                : key.contains(".webp\"") ? "image/webp" : "application/pdf");
        files.download(file.fileRef(), response.getOutputStream());
    }

    @GetMapping("/export")
    @ApiResponse(responseCode = "200", description = "下载成功",
            content = @Content(mediaType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", schema = @Schema(type = "string", format = "binary")))
    @Operation(operationId = "financeInvoiceExport", summary = "进销项发票台账导出",
            description = "同列表的筛选和排序。待开按进入待开时间，已开按首次登记时间合并倒排。")
    public void export(@Parameter(hidden = true) @RequestAttribute Actor actor,
            @Parameter(description = "待开票或已开票。", schema = @Schema(implementation = String.class, allowableValues = {"PENDING", "ISSUED"}))
            @RequestParam InvoiceStatus status,
            @Parameter(description = KEYWORD_SCOPE) @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String businessType,
                       @RequestParam(required = false) String invoiceType, HttpServletResponse response) throws IOException {
        var query = queries.exportQuery(actor, status, keyword, businessType, invoiceType);
        Map<String, Map<String, String>> labels = new HashMap<>();
        dictionaries.options(List.of("finance_invoice_status", "finance_invoice_type", "finance_invoice_business_type",
                "tax_rate"), true).forEach((group, items) -> labels.put(group,
                        items.stream().collect(Collectors.toMap(DictOption::code, DictOption::label))));
        long count;
        try (var sheet = new ExcelExport("发票申请单", "业务类型", "申请方", "关联单号", "发票抬头",
                "纳税人识别号", "开票金额", "发票类型", "税率", "发票号码", "状态")) {
            sheet.widths(27, 16, 38, 49, 44, 35, 22, 23, 14, 29, 14);
            count = queries.exportRows(actor, query, r -> {
                // 进项票直接关联应付单，没有商户开票申请。票号仅取实际登记的票面号码。
                sheet.dataRow(textOrDash(r.payableNo() == null ? r.requestNo() : null),
                        label(labels, "finance_invoice_business_type", r.businessType()), textOrDash(r.applicant()),
                        textOrDash(r.payableNo() == null ? String.join("、", r.orderNos()) : r.payableNo()),
                        textOrDash(r.title()), textOrDash(r.taxNo()),
                        r.totalAmount(), textOrDash(label(labels, "finance_invoice_type", r.invoiceType())),
                        ExcelExport.percent(TaxRateCount.display(label(labels, "tax_rate", r.taxRate()))),
                        textOrDash(r.invoiceNo()),
                        label(labels, "finance_invoice_status", r.status().name()));
            });
            sheet.write(response, "invoices.xlsx");
        }
        queries.exported(actor, query, count);
    }

    private static String textOrDash(String value) {
        return value == null || value.isBlank() ? "-" : value;
    }

    private static String label(Map<String, Map<String, String>> labels, String group, String code) {
        return code == null ? null : labels.get(group).getOrDefault(code, code);
    }

    @PutMapping("/{requestNo}")
    @ApiResponse(responseCode = "200", description = "请求成功", useReturnTypeSchema = true)
    @Operation(operationId = "financeInvoiceEdit", summary = "待开票申请资料变更")
    public InvoiceMutation edit(@Parameter(hidden = true) @RequestAttribute Actor actor, @PathVariable String requestNo,
                                @RequestHeader("Idempotency-Key") String key, @RequestBody InvoiceEditInput body) {
        return commands.edit(actor, requestNo, body.version(), new InvoiceProfile(body.title(), body.taxNo(),
                body.receiveEmail(), body.invoiceType(), body.taxRate()), key);
    }

    @DeleteMapping("/{requestNo}")
    @ApiResponse(responseCode = "200", description = "请求成功", useReturnTypeSchema = true)
    @Operation(operationId = "financeInvoiceCancel", summary = "待开票申请撤销",
            description = "撤销后释放对应开票额度。")
    public InvoiceMutation cancel(@Parameter(hidden = true) @RequestAttribute Actor actor, @PathVariable String requestNo,
                                  @RequestHeader("Idempotency-Key") String key, @RequestParam long version) {
        return commands.cancel(actor, requestNo, version, key);
    }

    @PostMapping(value = "/{requestNo}/issue", consumes = "multipart/form-data")
    @ApiResponse(responseCode = "200", description = "请求成功", useReturnTypeSchema = true)
    @Operation(operationId = "financeInvoiceIssue", summary = "待开票原件登记",
            description = "需待开票菜单及登记开票权限。商户传申请号，供应商传明确待开的应付单号。仅限首次登记，支持单个 PDF 或图片。")
    public InvoiceMutation issue(@Parameter(hidden = true) @RequestAttribute Actor actor, @PathVariable String requestNo,
                                 @RequestHeader("Idempotency-Key") String key, @RequestParam MultipartFile file,
                                 @RequestParam long version, @RequestParam(required = false) String invoiceNo,
                                 @RequestParam(required = false) String issuedAt) {
        return commands.issue(actor, requestNo, key, file, version, invoiceNo, issuedAt);
    }

    @PostMapping(value = "/{requestNo}/file", consumes = "multipart/form-data")
    @ApiResponse(responseCode = "200", description = "请求成功", useReturnTypeSchema = true)
    @Operation(operationId = "financeInvoiceReplace", summary = "替换已开发票原件",
            description = "支持销项及进项发票，替换后保留历史版本。发票台账可传单个 PDF 或图片。")
    public InvoiceMutation replace(@Parameter(hidden = true) @RequestAttribute Actor actor, @PathVariable String requestNo,
                                   @RequestHeader("Idempotency-Key") String key, @RequestParam MultipartFile file,
                                   @RequestParam long version, @RequestParam(required = false) String invoiceNo,
                                   @RequestParam(required = false) String issuedAt) {
        return commands.replace(actor, requestNo, key, file, version, invoiceNo, issuedAt);
    }

    @PreAuthorize("hasAuthority('payables.invoice') and hasAuthority('payables')")
    @PostMapping(value = "/supplier/{payableNo}", consumes = "multipart/form-data")
    @ApiResponse(responseCode = "200", description = "请求成功", useReturnTypeSchema = true)
    @Operation(operationId = "financeSupplierInvoice", summary = "供应商进项发票登记与替换",
            description = "从供应商账款登记或替换进项发票图片。")
    public InvoiceMutation supplier(@Parameter(hidden = true) @RequestAttribute Actor actor, @PathVariable String payableNo,
                                    @RequestHeader("Idempotency-Key") String key, @RequestParam MultipartFile file,
                                    @RequestParam long version, @RequestParam(required = false) String invoiceNo,
                                    @RequestParam(required = false) String issuedAt) {
        return commands.supplier(actor, payableNo, key, file, version, invoiceNo, issuedAt);
    }
}
