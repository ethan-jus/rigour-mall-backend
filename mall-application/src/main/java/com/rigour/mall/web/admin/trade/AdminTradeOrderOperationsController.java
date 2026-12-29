package com.rigour.mall.web.admin.trade;

import com.rigour.mall.config.OrderRequestLogFilter;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.trade.api.OrderCollectionGroup;
import com.rigour.mall.trade.api.OrderFulfillmentStatus;
import com.rigour.mall.trade.api.OrderPaymentStage;
import com.rigour.mall.trade.api.OrderPaymentStatus;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.usecase.trade.ManageOrderOperations;
import com.rigour.mall.usecase.trade.OrderAdjustmentCommand;
import com.rigour.mall.usecase.trade.OrderExports;
import com.rigour.mall.usecase.trade.OrderListCriteria;
import com.rigour.mall.usecase.trade.view.OrderAdjustmentResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 订单导出和受严格状态保护的后台订单操作。 */
@RestController
@Tag(name = "后台订单")
@RequestMapping("/api/admin/v1/trade/orders")
@PreAuthorize("hasAuthority('orders')")
class AdminTradeOrderOperationsController {
    private static final Logger LOG = LoggerFactory.getLogger(AdminTradeOrderOperationsController.class);
    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private final OrderExports exports;
    private final ManageOrderOperations operations;

    AdminTradeOrderOperationsController(OrderExports exports, ManageOrderOperations operations) {
        this.exports = exports;
        this.operations = operations;
    }

    @Operation(operationId = "orderAdminExport", summary = "销售订单台账与明细导出",
            description = "按后台订单列表的同一筛选查询并导出 Excel。指定订单号后仅导出该笔商品明细。")
    @ApiResponse(responseCode = "200", description = "Excel 工作簿", headers = {
            @Header(name = "Content-Disposition", description = "UTF-8 附件名"),
            @Header(name = "X-Export-Count", description = "不含表头的数据行数")
    }, content = @Content(mediaType = XLSX, schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "403", description = "缺少全局订单查询和导出权限")
    @PreAuthorize("hasAuthority('orders.export')")
    @GetMapping(path = "/export", produces = XLSX)
    void export(@RequestAttribute Actor actor, @RequestParam(required = false) String orderNo,
                @RequestParam(required = false) String keyword,
                @RequestParam(required = false) OrderSettlementMode settlementMode,
                @RequestParam(required = false) OrderFulfillmentStatus displayStatus,
                @RequestParam(required = false) OrderPaymentStatus paymentStatus,
                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate orderDate,
                @RequestParam(required = false) OrderPaymentStage paymentStage,
                @RequestParam(required = false) OrderCollectionGroup collectionGroup,
                @Parameter(description = "仅返回含待审核售后申请的订单，需订单售后全局查看权限")
                @RequestParam(defaultValue = "false") boolean afterSalePendingReview,
                HttpServletRequest request, HttpServletResponse response) throws IOException {
        var filters = new OrderListCriteria(keyword, settlementMode, displayStatus, paymentStatus, orderDate, paymentStage,
                collectionGroup, afterSalePendingReview, 1, 100);
        try (var file = exports.prepare(actor, filters, orderNo)) {
            String filename = orderNo == null ? "订单列表-" + LocalDate.now(ZoneId.of("Asia/Shanghai")) : "订单明细-" + orderNo;
            var disposition = ContentDisposition.attachment().filename(filename + ".xlsx", StandardCharsets.UTF_8).build();
            response.setContentType(XLSX);
            response.setHeader(HttpHeaders.CONTENT_DISPOSITION, disposition.toString());
            response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
            response.setHeader("X-Export-Count", Long.toString(file.rowCount()));
            OrderRequestLogFilter.result(request, Map.of("exportCount", file.rowCount(), "singleOrder", orderNo != null));
            file.writeTo(response.getOutputStream());
        }
    }

    @Operation(operationId = "orderAdminAdjustPrice", summary = "销售订单折扣调整",
            description = "仅限权限和有效期内的待支付现金单。新俱乐部现金单只可严格降价或恢复首次确认金额，"
                    + "无需再次短信核验。历史俱乐部单、已有支付尝试或其他下游业务的俱乐部单不可操作。个人单沿用原规则。")
    @ApiResponse(responseCode = "200", description = "当前价格版本及金额", content = @Content(
            mediaType = "application/json", schema = @Schema(implementation = OrderAdjustmentResult.class)))
    @ApiResponse(responseCode = "409", description = "订单、规则或请求状态冲突")
    @PreAuthorize("hasAuthority('orders.priceAdjust')")
    @PostMapping("/{orderNo}/price-adjustments")
    OrderAdjustmentResult adjust(@RequestAttribute Actor actor,
                                 @Parameter(description = "稳定订单号码") @PathVariable String orderNo,
                                 @RequestHeader("Idempotency-Key") String key,
                                 @Valid @RequestBody OrderAdjustmentCommand command, HttpServletRequest request) {
        LOG.info("订单折扣入参 traceId={} action={} version={} ruleId={} rateBps={} hasReason={}",
                MDC.get("orderTraceId"), command.action(), command.version(), command.ruleId(), command.rateBps(),
                command.reason() != null);
        var result = operations.adjust(actor, orderNo, command, key);
        OrderRequestLogFilter.result(request, Map.of("orderNo", orderNo, "version", result.version(),
                "action", command.action().name(), "pricingVersion", result.pricingVersion(), "payableAmount", result.payableAmount()));
        return result;
    }

    @Operation(operationId = "orderAdminDelete", summary = "未成交销售订单删除",
            description = "只允许对无支付、账款、合同、履约、发票或售后记录的未成交订单执行软删除。")
    @ApiResponse(responseCode = "204", description = "已删除")
    @ApiResponse(responseCode = "409", description = "当前状态有下游事实或订单版本已经变化")
    @PreAuthorize("hasAuthority('orders.delete')")
    @DeleteMapping("/{orderNo}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@RequestAttribute Actor actor, @PathVariable String orderNo, @RequestParam long version,
                @RequestHeader("Idempotency-Key") String key, HttpServletRequest request) {
        operations.delete(actor, orderNo, version, key);
        OrderRequestLogFilter.result(request, Map.of("orderNo", orderNo, "version", version, "deleted", true));
    }
}
