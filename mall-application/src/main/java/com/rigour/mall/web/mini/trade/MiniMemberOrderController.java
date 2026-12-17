package com.rigour.mall.web.mini.trade;

import com.rigour.mall.config.MiniBuyerPrincipal;
import com.rigour.mall.config.OrderRequestLogFilter;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.trade.api.OrderFulfillmentStatus;
import com.rigour.mall.trade.api.OrderPaymentStatus;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.usecase.trade.MiniMemberOrders;
import com.rigour.mall.usecase.trade.MiniOrderDetail;
import com.rigour.mall.usecase.trade.MiniOrderSummary;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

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

    MiniMemberOrderController(MiniMemberOrders orders) {
        this.orders = orders;
    }

    @GetMapping
    @ApiResponse(responseCode = "200", description = "请求成功", useReturnTypeSchema = true)
    @Operation(summary = "会员与门店订单列表", operationId = "miniOrders",
            description = "默认查询本人订单，负责人可按授权查询本门店订单。")
    PageResponse<MiniOrderSummary> orders(@AuthenticationPrincipal MiniBuyerPrincipal buyer,
            @Parameter(description = "默认本人，true 仅查询当前负责的门店") @RequestParam(defaultValue = "false") boolean managed,
            @Parameter(description = "负责人视图可限定单一俱乐部编码") @RequestParam(required = false) String clubCode,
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

    @PostMapping("/{orderNo}/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "未支付现金订单取消", operationId = "cancelMiniOrder",
            description = "仅限本人尚未发起支付的现金订单。")
    @ApiResponse(responseCode = "409", description = "已有下游业务、版本冲突或请求键冲突")
    void cancel(@AuthenticationPrincipal MiniBuyerPrincipal buyer, @PathVariable String orderNo,
                @RequestParam long version, @RequestHeader("Idempotency-Key") String key, HttpServletRequest request) {
        orders.act(buyer.userId(), orderNo, version, key, true);
        OrderRequestLogFilter.result(request, Map.of("订单号", orderNo, "原版本", version, "结果", "取消成功"));
    }

    @PostMapping("/{orderNo}/reminders")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "会员订单催发货登记", description = "记录催发货时间和操作，不代表仓管已读。", operationId = "remindMiniOrder")
    @ApiResponse(responseCode = "409", description = "当前无需发货、版本冲突或请求键冲突")
    void remind(@AuthenticationPrincipal MiniBuyerPrincipal buyer, @PathVariable String orderNo,
                @RequestParam long version, @RequestHeader("Idempotency-Key") String key, HttpServletRequest request) {
        orders.act(buyer.userId(), orderNo, version, key, false);
        OrderRequestLogFilter.result(request, Map.of("订单号", orderNo, "原版本", version, "结果", "已登记"));
    }
}
