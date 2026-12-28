package com.rigour.mall.web.mini.hawk;

import com.rigour.mall.config.MiniBuyerPrincipal;
import com.rigour.mall.usecase.hawk.HawkRenewals;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/mini/v1/hawk")
@Tag(name = "小程序设备续约", description = "有效俱乐部管理员续租，支付及授权结果以台球系统为准")
@SecurityRequirement(name = "miniBearer")
@ApiResponse(responseCode = "400", description = "参数、设备或续约期限不合法")
@ApiResponse(responseCode = "401", description = "需重新微信登录")
@ApiResponse(responseCode = "403", description = "手机号未核验或无操作权限")
@ApiResponse(responseCode = "404", description = "订单不存在或不可见")
@ApiResponse(responseCode = "409", description = "报价或订单状态变化，请刷新")
@ApiResponse(responseCode = "502", description = "上游响应异常，请先查询原单")
@ApiResponse(responseCode = "503", description = "台球服务未配置")
class MiniHawkRenewalController {
    private final HawkRenewals renewals;

    MiniHawkRenewalController(HawkRenewals renewals) {
        this.renewals = renewals;
    }

    record HawkQuoteRequest(
            @Schema(description = "俱乐部 ID", example = "12") @NotNull @Min(1) Integer clubId,
            @Schema(description = "生效套餐 ID", example = "plan01") @NotBlank @Size(max = 36) String packageId,
            @Schema(description = "指定同店设备 ID，整店时省略", example = "[101,102]")
            @Size(min = 1, max = 100) List<@NotNull @Min(1) Integer> deviceIds,
            @Schema(description = "是否整店续约，默认否") Boolean allDevices,
            @Schema(description = "自定义套餐必填目标年月，固定套餐省略", example = "2028-06")
            @Pattern(regexp = "[0-9]{4}-(0[1-9]|1[0-2])") String targetMonth) {}

    record HawkOrderRequest(
            @Schema(description = "本人有效报价 ID", example = "12345678-1234-1234-1234-123456789abc")
            @NotBlank @Pattern(regexp = "[a-f0-9-]{36}") String quoteId,
            @Schema(description = "幂等请求号，超时重试沿用", example = "renewal_001")
            @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{1,64}") String requestId) {}

    @GetMapping("/clubs/{clubId}/device-summary")
    @Operation(operationId = "miniHawkRenewalSummary", summary = "查询设备统计与待付提醒", description = "统计本人管理俱乐部的设备和待付款单")
    @ApiResponse(responseCode = "200", description = "统计本人管理俱乐部的设备和待付款单", useReturnTypeSchema = true)
    HawkRenewals.Summary summary(
            @Parameter(hidden = true) @AuthenticationPrincipal MiniBuyerPrincipal buyer,
            @Parameter(description = "俱乐部 ID") @PathVariable @Min(1) int clubId) {
        return renewals.member(buyer, "summary", Map.of("clubId", clubId), HawkRenewals.Summary.class);
    }

    @GetMapping("/renewal-packages")
    @Operation(operationId = "miniHawkRenewalPackages", summary = "查询设备续租套餐", description = "读取台球系统生效配置")
    @ApiResponse(responseCode = "200", description = "读取台球系统生效配置", useReturnTypeSchema = true)
    HawkRenewals.Plans packages(
            @Parameter(hidden = true) @AuthenticationPrincipal MiniBuyerPrincipal buyer) {
        return renewals.member(buyer, "packages", Map.of(), HawkRenewals.Plans.class);
    }

    @PostMapping("/renewal-quotes")
    @Operation(operationId = "miniHawkRenewalQuote", summary = "获取逐台续约报价", description = "报价有效期30分钟，整店排除采购设备")
    @ApiResponse(responseCode = "200", description = "报价有效期30分钟，整店排除采购设备", useReturnTypeSchema = true)
    HawkRenewals.Quote quote(
            @Parameter(hidden = true) @AuthenticationPrincipal MiniBuyerPrincipal buyer,
            @Valid @RequestBody HawkQuoteRequest input) {
        return renewals.member(buyer, "quote", input, HawkRenewals.Quote.class);
    }

    @PostMapping("/renewal-orders")
    @Operation(operationId = "miniHawkRenewalCreate", summary = "生成待付款续约单", description = "按报价生成订单，不调起微信")
    @ApiResponse(responseCode = "201", description = "按报价生成订单，不调起微信", useReturnTypeSchema = true)
    @org.springframework.web.bind.annotation.ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    HawkRenewals.Order create(
            @Parameter(hidden = true) @AuthenticationPrincipal MiniBuyerPrincipal buyer,
            @Valid @RequestBody HawkOrderRequest input) {
        return renewals.member(buyer, "create", input, HawkRenewals.Order.class);
    }

    @GetMapping("/renewal-orders")
    @Operation(operationId = "miniHawkRenewalList", summary = "分页查询续约记录", description = "跨端已付款记录共用，待付仅本人可见")
    @ApiResponse(responseCode = "200", description = "跨端已付款记录共用，待付仅本人可见", useReturnTypeSchema = true)
    HawkRenewals.Orders list(
            @Parameter(hidden = true) @AuthenticationPrincipal MiniBuyerPrincipal buyer,
            @Parameter(description = "俱乐部 ID") @RequestParam(required = false) @Min(1) Integer clubId,
            @Parameter(description = "UNPAID、PAID 或 CLOSED") @RequestParam(required = false)
            @Pattern(regexp = "UNPAID|PAID|CLOSED") String payStatus,
            @Parameter(description = "页码") @RequestParam(defaultValue = "1") @Min(1) int page,
            @Parameter(description = "每页条数") @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        var filters = new java.util.HashMap<String, Object>();
        filters.put("clubId", clubId);
        filters.put("payStatus", payStatus);
        filters.put("pageNum", page);
        filters.put("pageSize", size);
        return renewals.member(buyer, "list", filters, HawkRenewals.Orders.class);
    }

    @GetMapping("/renewal-orders/{orderNo}")
    @Operation(operationId = "miniHawkRenewalDetail", summary = "查询续约单详情", description = "返回逐台期限和实际生效状态")
    @ApiResponse(responseCode = "200", description = "返回逐台期限和实际生效状态", useReturnTypeSchema = true)
    HawkRenewals.Order detail(
            @Parameter(hidden = true) @AuthenticationPrincipal MiniBuyerPrincipal buyer,
            @Parameter(description = "台球续约订单号") @PathVariable @Pattern(regexp = "DR[a-f0-9]{30}") String orderNo) {
        return renewals.member(buyer, "detail", Map.of("orderNo", orderNo), HawkRenewals.Order.class);
    }

    @PostMapping("/renewal-orders/{orderNo}/pay")
    @Operation(operationId = "miniHawkRenewalPay", summary = "发起续约微信支付", description = "仅本人商城待付单可操作，返回微信调起参数")
    @ApiResponse(responseCode = "200", description = "仅本人商城待付单可操作，返回微信调起参数", useReturnTypeSchema = true)
    HawkRenewals.Payment pay(
            @Parameter(hidden = true) @AuthenticationPrincipal MiniBuyerPrincipal buyer,
            @Parameter(description = "台球续约订单号") @PathVariable @Pattern(regexp = "DR[a-f0-9]{30}") String orderNo) {
        return renewals.member(buyer, "pay", Map.of("orderNo", orderNo), HawkRenewals.Payment.class);
    }

    @PostMapping("/renewal-orders/{orderNo}/cancel")
    @Operation(operationId = "miniHawkRenewalCancel", summary = "取消本人商城续约单", description = "已尝试支付时先核实微信关单结果")
    @ApiResponse(responseCode = "200", description = "已尝试支付时先核实微信关单结果", useReturnTypeSchema = true)
    HawkRenewals.Order cancel(
            @Parameter(hidden = true) @AuthenticationPrincipal MiniBuyerPrincipal buyer,
            @Parameter(description = "台球续约订单号") @PathVariable @Pattern(regexp = "DR[a-f0-9]{30}") String orderNo) {
        return renewals.member(buyer, "cancel", Map.of("orderNo", orderNo), HawkRenewals.Order.class);
    }

    @PostMapping("/renewal-orders/{orderNo}/sync")
    @Operation(operationId = "miniHawkRenewalSync", summary = "主动核对续约支付结果", description = "按原订单查单并同步履约状态")
    @ApiResponse(responseCode = "200", description = "按原订单查单并同步履约状态", useReturnTypeSchema = true)
    HawkRenewals.Order sync(
            @Parameter(hidden = true) @AuthenticationPrincipal MiniBuyerPrincipal buyer,
            @Parameter(description = "台球续约订单号") @PathVariable @Pattern(regexp = "DR[a-f0-9]{30}") String orderNo) {
        return renewals.member(buyer, "sync", Map.of("orderNo", orderNo), HawkRenewals.Order.class);
    }
}
