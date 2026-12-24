package com.rigour.mall.web.mini.trade;

import com.rigour.mall.config.MiniBuyerPrincipal;
import com.rigour.mall.config.OrderRequestLogFilter;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.trade.api.OrderFulfillmentStatus;
import com.rigour.mall.trade.api.OrderPaymentStatus;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.TradeError;
import com.rigour.mall.trade.api.TradeOrderAcceptances.AcceptedLine;
import com.rigour.mall.usecase.trade.MiniCreditSummary;
import com.rigour.mall.usecase.trade.MiniMemberOrders;
import com.rigour.mall.usecase.trade.MiniOrderDetail;
import com.rigour.mall.usecase.trade.MiniOrderSignatures;
import com.rigour.mall.usecase.trade.MiniOrderSummary;
import com.rigour.mall.web.BusinessForm;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.annotation.JsonDeserialize;

/** 只从会员身份中解析订单持有人。 */
@RestController
@RequestMapping("/api/mini/v1/trade/orders")
@Tag(name = "小程序订单")
@SecurityRequirement(name = "miniBearer")
@ApiResponse(responseCode = "400", description = "请求参数无效")
@ApiResponse(responseCode = "401", description = "小程序会员会话无效")
@ApiResponse(responseCode = "403", description = "会员或门店授权不可用")
@ApiResponse(responseCode = "404", description = "订单不存在或不可见")
class MiniMemberOrderController {
    private static final Logger LOG = LoggerFactory.getLogger(MiniMemberOrderController.class);
    private final MiniMemberOrders orders;

    private final MiniOrderSignatures signatures;

    MiniMemberOrderController(MiniMemberOrders orders, MiniOrderSignatures signatures) {
        this.signatures = signatures;
        this.orders = orders;
    }

    @GetMapping
    @ApiResponse(responseCode = "200", description = "请求成功", useReturnTypeSchema = true)
    @Operation(summary = "会员与门店订单列表", operationId = "miniOrders",
            description = "默认查询本人订单，负责人可按授权查询本门店订单。")
    PageResponse<MiniOrderSummary> orders(@AuthenticationPrincipal MiniBuyerPrincipal buyer,
            @Parameter(description = "默认本人，true 仅查询当前负责的门店") @RequestParam(defaultValue = "false") boolean managed,
            @Parameter(description = "本人订单可按历史俱乐部筛选，负责人视图仅限当前负责的俱乐部") @RequestParam(required = false) String clubCode,
            @Parameter(description = "订单号关键字，最长100字符") @RequestParam(required = false) String keyword,
            @RequestParam(required = false) OrderSettlementMode settlementMode,
            @RequestParam(required = false) OrderPaymentStatus paymentStatus,
            @RequestParam(required = false) OrderFulfillmentStatus orderStatus,
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size,
            HttpServletRequest request) {
        LOG.info("查询会员订单，会员={}，负责人视图={}，方式={}，支付={}，履约={}，页码={}，页长={}",
                buyer.userId(), managed, settlementMode, paymentStatus, orderStatus, page, size);
        var result = orders.page(buyer.userId(), managed, clubCode, keyword, settlementMode, paymentStatus, orderStatus, page, size);
        OrderRequestLogFilter.result(request, Map.of("命中单数", result.total(), "返回单数", result.items().size()));
        return result;
    }

    @GetMapping("/credit-summary")
    @ApiResponse(responseCode = "200", description = "授权范围内的账期订单跨页统计", useReturnTypeSchema = true)
    @Operation(summary = "账期订单页签及临期、今日到期、逾期提醒数", operationId = "miniCreditSummary",
            description = "对应账期订单列表，按北京时间及后台提醒天数统计，临期不含今天到期，提前零天仅排除临期，不含已全额冲减未收款订单。")
    MiniCreditSummary creditSummary(@AuthenticationPrincipal MiniBuyerPrincipal buyer,
            @Parameter(description = "默认本人，true 仅查询当前负责的门店") @RequestParam(defaultValue = "false") boolean managed,
            @Parameter(description = "单一俱乐部编码，省略则使用可见范围") @RequestParam(required = false) String clubCode,
            HttpServletRequest request) {
        var summary = orders.creditSummary(buyer.userId(), managed, clubCode);
        OrderRequestLogFilter.result(request, Map.of("待支付", summary.unpaidCount(), "已支付", summary.paidCount(),
                "临期", summary.dueSoonCount(), "今日到期", summary.dueTodayCount(), "逾期", summary.overdueCount()));
        return summary;
    }

    @GetMapping("/{orderNo}")
    @ApiResponse(responseCode = "200", description = "请求成功", useReturnTypeSchema = true)
    @Operation(summary = "会员订单详情", operationId = "miniOrderDetail")
    MiniOrderDetail detail(@AuthenticationPrincipal MiniBuyerPrincipal buyer, @PathVariable String orderNo,
                           HttpServletRequest request) {
        var detail = orders.detail(buyer.userId(), orderNo);
        OrderRequestLogFilter.result(request, Map.of("订单号", orderNo, "实购及赠品行数", detail.items().size(),
                "支付状态", detail.order().paymentStatus(), "可申请开票", detail.canApplyInvoice()));
        return detail;
    }

    @GetMapping("/{orderNo}/logistics")
    @ApiResponse(responseCode = "200", description = "请求成功", useReturnTypeSchema = true)
    @Operation(summary = "会员订单物流与签收查询", operationId = "miniOrderLogistics")
    List<MiniOrderDetail.Shipment> logistics(@AuthenticationPrincipal MiniBuyerPrincipal buyer,
                                            @PathVariable String orderNo, HttpServletRequest request) {
        var rows = orders.logistics(buyer.userId(), orderNo);
        OrderRequestLogFilter.result(request, Map.of("订单号", orderNo, "运单数", rows.size()));
        return rows;
    }

    @Schema(name = "MiniOrderAcceptanceLine", additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
    static final class AcceptanceLine extends BusinessForm {
        @NotNull @Pattern(regexp = "SALE|GIFT")
        public String itemKind;

        @Schema(type = "string", description = "实购或赠品来源行 ID", requiredMode = Schema.RequiredMode.REQUIRED)
        @Positive
        public long itemId;

        @JsonDeserialize(using = OrderQuantityDeserializer.class)
        @NotNull @Positive
        public Integer acceptedQty;

        AcceptedLine toAcceptedLine() {
            checkFields(TradeError.SIGNATURE_ITEM_FIELD_INVALID);
            return new AcceptedLine(itemKind, itemId, acceptedQty, 0);
        }
    }

    @Schema(name = "MiniOrderAcceptanceRequest", additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
    static final class AcceptanceRequest extends BusinessForm {
        @NotEmpty
        public List<@NotNull @Valid AcceptanceLine> lines;
    }

    @PostMapping("/{orderNo}/shipments/{shipmentNo}/acceptance")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "确认收货（订单物流页）", operationId = "acceptMiniOrderShipment",
            description = "仅限下单人按单一配送批次逐行确认实收件数。拒收或短收须先处理配送差异。")
    @ApiResponse(responseCode = "204", description = "本批已签收，刷新订单查看最新状态")
    @ApiResponse(responseCode = "409", description = "批次不可签收、版本已变更或请求键冲突")
    void accept(@AuthenticationPrincipal MiniBuyerPrincipal buyer, @PathVariable String orderNo,
                @PathVariable String shipmentNo, @RequestParam long version,
                @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody AcceptanceRequest body,
                HttpServletRequest request) {
        body.checkFields(TradeError.SIGNATURE_FIELD_INVALID);
        var lines = body.lines.stream().map(AcceptanceLine::toAcceptedLine).toList();
        signatures.accept(buyer.userId(), orderNo, shipmentNo, version, key, lines);
        OrderRequestLogFilter.result(request, Map.of("订单号", orderNo, "配送批次", shipmentNo, "实签行数", lines.size()));
    }

    @PostMapping("/{orderNo}/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "取消现金订单", operationId = "cancelMiniOrder",
            description = "本人未发起支付时直接取消。已付未出库须先停发再按原实付发起整单原路退款，204 不代表退款到账。")
    @ApiResponse(responseCode = "409", description = "已有下游业务、版本冲突或请求键冲突")
    void cancel(@AuthenticationPrincipal MiniBuyerPrincipal buyer, @PathVariable String orderNo,
                @RequestParam long version, @RequestHeader("Idempotency-Key") String key, HttpServletRequest request) {
        orders.act(buyer.userId(), orderNo, version, key, true);
        OrderRequestLogFilter.result(request, Map.of("订单号", orderNo, "原版本", version, "结果", "取消成功"));
    }

    @PostMapping("/{orderNo}/reminders")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "会员订单催发货登记", description = "记录催发货时间、操作和待投递任务。仓储回执单独核实，登记成功不表示仓管已读。", operationId = "remindMiniOrder")
    @ApiResponse(responseCode = "409", description = "当前无需发货、版本冲突或请求键冲突")
    void remind(@AuthenticationPrincipal MiniBuyerPrincipal buyer, @PathVariable String orderNo,
                @RequestParam long version, @RequestHeader("Idempotency-Key") String key, HttpServletRequest request) {
        orders.act(buyer.userId(), orderNo, version, key, false);
        OrderRequestLogFilter.result(request, Map.of("订单号", orderNo, "原版本", version, "结果", "已登记"));
    }
}
