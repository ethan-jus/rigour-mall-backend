package com.rigour.mall.web.admin.trade;

import com.rigour.mall.config.OrderRequestLogFilter;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.trade.api.OrderCollectionGroup;
import com.rigour.mall.trade.api.OrderFulfillmentStatus;
import com.rigour.mall.trade.api.OrderPaymentStage;
import com.rigour.mall.trade.api.OrderPaymentStatus;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.usecase.trade.ManageOrderQueries;
import com.rigour.mall.usecase.trade.OrderListCriteria;
import com.rigour.mall.usecase.trade.view.OrderDetail;
import com.rigour.mall.usecase.trade.view.OrderListPage;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 运营后台订单列表和详情入口。 */
@RestController
@Tag(name = "后台订单")
@RequestMapping("/api/admin/v1/trade/orders")
@PreAuthorize("hasAuthority('orders')")
public class AdminTradeOrderController {
    private final ManageOrderQueries useCase;

    AdminTradeOrderController(ManageOrderQueries useCase) {
        this.useCase = useCase;
    }

    @Operation(operationId = "orderAdminList", summary = "销售订单列表",
            description = "按条件分页查询订单。本页及统计使用同一已授权筛选范围。现金支付或账期授权的阶段与实际支付状态可分别筛选。")
    @ApiResponse(responseCode = "200", description = "分页订单列表与当前筛选统计",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = OrderListPage.class)))
    @ApiResponse(responseCode = "400", description = "分页、日期或筛选条件无效",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "401", description = "管理端登录凭据无效",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "403", description = "缺少订单全局查询权限",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
    @GetMapping
    OrderListPage list(@RequestAttribute Actor actor, HttpServletRequest request,
            @Parameter(description = "订单编号、俱乐部名称、下单用户名称或用户编码")
            @RequestParam(required = false) String keyword,
            @Parameter(description = "现金 CASH 或账期 CREDIT") @RequestParam(required = false) OrderSettlementMode settlementMode,
            @Parameter(description = "订单履约四态，未放行与取消不匹配任何履约状态") @RequestParam(required = false) OrderFulfillmentStatus displayStatus,
            @Parameter(description = "实际支付状态，账期已签约仍可未结清")
            @RequestParam(required = false) OrderPaymentStatus paymentStatus,
            @Parameter(description = "下单日期，按 Asia/Shanghai 计算") @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate orderDate,
            @Parameter(description = "待现金支付/账期授权或已放行")
            @RequestParam(required = false) OrderPaymentStage paymentStage,
            @Parameter(description = "账期应收状态，OUTSTANDING 待结清，SETTLED 已结清")
            @RequestParam(required = false) OrderCollectionGroup collectionGroup,
            @Parameter(description = "仅返回含待审核售后申请的订单，需订单售后全局查看权限")
            @RequestParam(defaultValue = "false") boolean afterSalePendingReview,
            @Parameter(description = "从 1 开始的页码") @RequestParam(defaultValue = "1") int page,
            @Parameter(description = "单页 1 至 100 条") @RequestParam(defaultValue = "20") int size) {
        var result = useCase.list(actor, new OrderListCriteria(keyword, settlementMode, displayStatus, paymentStatus,
                orderDate, paymentStage, collectionGroup, afterSalePendingReview, page, size));
        OrderRequestLogFilter.result(request, Map.of("page", result.page(), "size", result.size(),
                "itemCount", result.items().size(), "total", result.total()));
        return result;
    }

    @Operation(operationId = "orderAdminDetail", summary = "销售订单详情",
            description = "按订单号查询商品快照、支付、发票、配送、售后和日志。缺少真实关联事实时返回空值或空集合。")
    @ApiResponse(responseCode = "200", description = "订单及其关联信息",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = OrderDetail.class)))
    @ApiResponse(responseCode = "400", description = "订单号或售后号格式无效",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "401", description = "管理端登录凭据无效",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "403", description = "缺少订单全局查询权限",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "404", description = "订单或其聚焦售后不存在",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
    @GetMapping("/{orderNo}")
    OrderDetail detail(@RequestAttribute Actor actor, HttpServletRequest request, HttpServletResponse response,
            @Parameter(description = "已保存的订单业务编号，支持按原编号查询历史订单", example = "DD126160017817604097")
            @PathVariable String orderNo,
            @Parameter(description = "可选售后焦点，必须属于当前订单") @RequestParam(required = false) String focusAfterSaleNo) {
        response.setHeader("Cache-Control", "private, no-store");
        var result = useCase.detail(actor, orderNo, focusAfterSaleNo);
        OrderRequestLogFilter.result(request, Map.of("orderNo", result.order().orderNo(), "version", result.order().version(),
                "displayStatus", java.util.Objects.toString(result.order().displayStatus(), "—"),
                "paymentStatus", result.order().paymentStatus(), "itemCount", result.items().size(),
                "shipmentCount", result.logistics().legs().size(), "afterSaleCount", result.afterSales().size()));
        return result;
    }
}
