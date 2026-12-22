package com.rigour.mall.web.mini.trade;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.rigour.mall.config.MiniBuyerPrincipal;
import com.rigour.mall.integration.wechatpay.WechatPayClient;
import com.rigour.mall.usecase.payment.WechatPrepayment;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 小程序现金订单微信预支付。会员身份仅来自小程序独立安全链。 */
@RestController
@RequestMapping("/api/mini/v1/trade/orders")
@Tag(name = "小程序支付")
@SecurityRequirement(name = "miniBearer")
@ApiResponse(responseCode = "400", description = "报价版本缺失或格式无效",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "401", description = "需要当前微信绑定会员的小程序会话",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "404", description = "订单不存在或不可见",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "409", description = "订单已支付、价格变更、流水待核对或支付处理中",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "503", description = "微信支付能力尚未开通",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
class MiniPaymentController {
    private final WechatPrepayment prepayment;

    MiniPaymentController(WechatPrepayment prepayment) {
        this.prepayment = prepayment;
    }

    record PrepayRequest(@NotNull @Min(1) Integer pricingVersion) {}

    record PrepayResponse(String appId, String timeStamp, String nonceStr,
                          @JsonProperty("package") String packageValue, String signType, String paySign) {
        static PrepayResponse from(WechatPayClient.JsapiPay pay) {
            return new PrepayResponse(pay.appId(), pay.timeStamp(), pay.nonceStr(), pay.packageValue(),
                    pay.signType(), pay.paySign());
        }
    }

    @Operation(summary = "发起微信小程序预支付",
            description = "提交当前订单报价版本；已存在待支付流水时先查单决定，不重复下单；结果不明时请稍后重试，禁止换单号重下。")
    @ApiResponse(responseCode = "200", description = "返回 wx.requestPayment 调起参数")
    @PostMapping("/{orderNo}/payments")
    PrepayResponse prepay(@AuthenticationPrincipal MiniBuyerPrincipal buyer, @PathVariable String orderNo,
                          @Valid @RequestBody PrepayRequest body) {
        return PrepayResponse.from(prepayment.prepay(buyer.userId(), buyer.appId(), buyer.openId(), orderNo,
                body.pricingVersion()));
    }
}
