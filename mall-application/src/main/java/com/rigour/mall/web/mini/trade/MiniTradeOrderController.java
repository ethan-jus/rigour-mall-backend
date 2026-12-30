package com.rigour.mall.web.mini.trade;

import com.rigour.mall.config.MiniBuyerPrincipal;
import com.rigour.mall.config.OrderRequestLogFilter;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.TradeError;
import com.rigour.mall.usecase.trade.checkout.CheckoutSource;
import com.rigour.mall.usecase.trade.checkout.MiniCheckout;
import com.rigour.mall.usecase.trade.checkout.OrderIntention;
import com.rigour.mall.usecase.trade.checkout.OrderQuote;
import com.rigour.mall.usecase.trade.checkout.PurchaseLine;
import com.rigour.mall.usecase.trade.checkout.SubmittedOrder;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 会员身份只来自小程序独立安全链。 */
@RestController
@RequestMapping("/api/mini/v1/trade/orders")
@Tag(name = "小程序订单")
@SecurityScheme(name = "miniBearer", type = SecuritySchemeType.HTTP, scheme = "bearer")
@SecurityRequirement(name = "miniBearer")
@ApiResponse(responseCode = "400", description = "请求字段缺失、数量或格式无效",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "401", description = "需要有效的小程序会员会话",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "403", description = "缺少采购资格、手机号核验或本次负责人授权",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "404", description = "俱乐部、收货地址不存在或不属于本次采购主体",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "409", description = "商品、账期、报价、购物车或幂等键冲突",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
class MiniTradeOrderController {
    private static final Logger LOG = LoggerFactory.getLogger(MiniTradeOrderController.class);
    private final MiniCheckout checkout;

    MiniTradeOrderController(MiniCheckout checkout) {
        this.checkout = checkout;
    }

    @PostMapping("/quote")
    @Operation(operationId = "orderShopQuote", summary = "商城订单预结算",
            description = "已核验手机号的会员按在售规格询价。唯一俱乐部可默认使用，多俱乐部必须明确选择。现金报价 approvalRequired=false，仅账期需要负责人验证。现金报价最长 10 分钟，账期报价及签署前电子章最长 15 分钟且不跨北京自然日。账期预结算返回所选生效版本的合同预览和预计到期日。按签约信息、模板条款和成交明细分区阅读，整份合同一起签署。本店采购身份核实后可返回电子章短时链接，有效报价内可单独刷新电子章。预览不建单、不产生应收、不代表签署。")
    @ApiResponse(responseCode = "200", description = "本次有效确认报价",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = OrderQuote.class)))
    OrderQuote quote(@AuthenticationPrincipal MiniBuyerPrincipal buyer, @Valid @RequestBody QuoteOrderRequest body,
            HttpServletRequest request, HttpServletResponse response) {
        response.setHeader("Cache-Control", "private, no-store");
        var scope = intent(buyer, body.clubId(), body.addressId(), body.settlementMode(), body.termCode(),
                body.source(), body.items());
        var ids = body.promotionSelectionIds();
        var quote = checkout.quote(scope, ids == null || ids.isEmpty() ? null : ids.getFirst());
        OrderRequestLogFilter.result(request, Map.of("商品原价", quote.goodsAmount(), "优惠", quote.discountAmount(),
                "应付", quote.payableAmount(), "明细数", quote.items().size(), "需负责人验证", quote.approvalRequired(),
                "截止时间", quote.expiresAt()));
        return quote;
    }

    record RefreshQuoteSeal(
            @Schema(description = "原预结算购买范围，赠品选择以原报价为准")
            @NotNull(message = "缺少原预结算信息") @Valid QuoteOrderRequest order,
            @Schema(description = "同一会员该笔尚未提交的账期报价凭据")
            @NotBlank(message = "请重新预结算") @Size(min = 1, max = 512, message = "预结算凭证长度无效") String quoteToken) {
        @Override
        public String toString() {
            return "RefreshQuoteSeal[redacted]";
        }
    }

    record QuoteSealLink(@Schema(description = "与原报价同时到期的私有电子章临时地址，无章或暂不可用时为空")
                         String sealUrl) {
        @Override
        public String toString() {
            return "QuoteSealLink[redacted]";
        }
    }

    @PostMapping(value = "/quote/contract-seal", produces = "application/json")
    @Operation(operationId = "orderShopQuoteSeal", summary = "刷新原账期报价的电子章",
            description = "复核会员、原购买范围、报价有效期、签署授权及合同版本。仅更新图片链接，不续期或换单。报价过期或合同变化请重新预结算并确认，已提交请查看本人订单合同。")
    @ApiResponse(responseCode = "200", useReturnTypeSchema = true, description = "仅返回原报价电子章链接")
    @ApiResponse(responseCode = "503", description = "电子章暂不可用，可使用原报价在有效期内重试")
    QuoteSealLink refreshSeal(@AuthenticationPrincipal MiniBuyerPrincipal buyer, @Valid @RequestBody RefreshQuoteSeal body,
                              HttpServletResponse response) {
        response.setHeader("Cache-Control", "private, no-store");
        var order = body.order();
        var scope = intent(buyer, order.clubId(), order.addressId(), order.settlementMode(), order.termCode(),
                order.source(), order.items());
        return new QuoteSealLink(checkout.refreshQuoteSeal(scope, body.quoteToken()));
    }

    @PostMapping
    @Operation(operationId = "orderShopCreate", summary = "商城订单提交",
            description = "按报价原始范围提交。账期先核对本人手签、授权、合同并归档，成功才建单放行。个人及俱乐部现金均免负责人短信，不传 approvalToken 或手签。相同请求号及内容返回原单，换号消费相同报价返回 409。")
    @ApiResponse(responseCode = "201", description = "首次建单成功",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = SubmittedOrder.class)))
    @ApiResponse(responseCode = "200", description = "已成交的同一请求重试，复用原单",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = SubmittedOrder.class)))
    ResponseEntity<SubmittedOrder> submit(@AuthenticationPrincipal MiniBuyerPrincipal buyer,
            @Parameter(description = "同买家重试复用相同请求号，1 至 128 个可打印 ASCII 字符，不含空格和逗号。")
            @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody SubmitOrderRequest body,
            HttpServletRequest request) {
        validateKey(key);
        var scope = intent(buyer, body.clubId(), body.addressId(), body.settlementMode(), body.termCode(),
                body.source(), body.items());
        var result = checkout.submit(scope, key, body.quoteToken(), body.buyerNote(), body.approvalToken(),
                body.creditSignature());
        var order = result.order();
        OrderRequestLogFilter.result(request, Map.of("订单号", order.orderNo(), "应付", order.payableAmount(),
                "支付状态", order.paymentStatus(), "幂等重放", result.replayed(), "下一步", order.nextAction()));
        return ResponseEntity.status(result.replayed() ? 200 : 201).body(order);
    }

    @GetMapping(value = "/submission-result", produces = "application/json")
    @Operation(operationId = "orderShopSubmissionResult", summary = "商城订单提交结果查询",
            description = "仅查本人原请求号。返回首次提交回执，当前状态以订单详情为准。404 表示暂未查到，可能仍在处理，禁止换号重复下单。")
    @ApiResponse(responseCode = "200", description = "本人本次请求的首次成功回执", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "404", description = "暂未查到本人该次提交记录，可能处理中")
    SubmittedOrder submissionResult(@AuthenticationPrincipal MiniBuyerPrincipal buyer,
            @Parameter(description = "本次提交所用原请求号。") @RequestHeader("Idempotency-Key") String key) {
        validateKey(key);
        return checkout.submissionResult(buyer.userId(), key);
    }

    private static void validateKey(String key) {
        if (key.indexOf(',') >= 0 || !key.matches("[!-~]{1,128}")) {
            throw TradeError.SUBMISSION_KEY_INVALID.field("Idempotency-Key");
        }
    }

    private OrderIntention intent(MiniBuyerPrincipal buyer, String clubId, String addressId,
            OrderSettlementMode mode, String term, CheckoutSource source, List<CheckoutItemRequest> items) {
        var intent = new OrderIntention(buyer.userId(), TradeRequestIds.club(clubId),
                TradeRequestIds.positive(addressId, "addressId", TradeError.ADDRESS_ID_INVALID),
                mode, term, source,
                items.stream().map(item -> new PurchaseLine(item.offerId(), item.skuCode(), item.quantity())).toList());
        LOG.info("结算入参 traceId={} 会员ID={} 俱乐部ID={} 来源={} 支付方式={} 档位={} 货架数量={}",
                MDC.get("orderTraceId"), buyer.userId(), clubId, intent.source(), mode, term,
                intent.items().stream().map(item -> item.offerId().replaceAll("[^A-Za-z0-9_.-]", "_")
                        + "×" + item.quantity()).toList());
        return intent;
    }
}
