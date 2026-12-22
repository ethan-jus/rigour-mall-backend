package com.rigour.mall.web.admin.trade;

import com.rigour.mall.config.OrderRequestLogFilter;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.usecase.payment.RefundRetryCommands;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 管理端退款失败重试，仅对已明确失败且核实的退款轮次生效。 */
@RestController
@Tag(name = "后台订单退款")
@RequestMapping("/api/admin/v1/orders")
class AdminOrderRefundController {
    private final RefundRetryCommands retries;

    AdminOrderRefundController(RefundRetryCommands retries) {
        this.retries = retries;
    }

    @Operation(operationId = "orderAdminRefundRetry", summary = "重试已失败的退款轮次",
            description = "仅允许对当前已明确失败且已核实未出款的退款轮次重试一次，复用原退款单号；"
                    + "同幂等键重复请求只重试一次。ABNORMAL 失败需先人工核对渠道原因。"
                    + "同一退款号已有关闭或异常记录，本轮查无时只查单不重发，请联系财务核对。"
                    + "PENDING 仅表示已创建重试轮次，不能据此认定微信已受理或退款成功，请刷新订单详情核对。")
    @ApiResponse(responseCode = "200", description = "已创建退款重试轮次，实际退款结果请查询订单详情")
    @ApiResponse(responseCode = "403", description = "缺少全局订单及退款失败重试权限")
    @ApiResponse(responseCode = "404", description = "订单或退款记录不存在")
    @ApiResponse(responseCode = "409", description = "退款轮次状态、失败凭据或幂等键冲突")
    @PreAuthorize("hasAuthority('orders.refundRetry')")
    @PostMapping("/{orderNo}/refunds/{refundNo}/retries")
    RefundRetryCommands.RetryResult retry(@RequestAttribute Actor actor,
                                     @Parameter(description = "稳定订单号码") @PathVariable String orderNo,
                                     @Parameter(description = "原退款单号") @PathVariable String refundNo,
                                     @RequestHeader("Idempotency-Key") String key,
                                     HttpServletRequest request) {
        var result = retries.retry(actor, orderNo, refundNo, key);
        OrderRequestLogFilter.result(request, Map.of("orderNo", orderNo, "refundNo", refundNo,
                "attemptNo", result.attemptNo(), "status", result.status()));
        return result;
    }
}
