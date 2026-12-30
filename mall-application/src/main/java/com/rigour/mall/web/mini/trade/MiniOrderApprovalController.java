package com.rigour.mall.web.mini.trade;

import com.rigour.mall.config.MiniBuyerPrincipal;
import com.rigour.mall.trade.api.TradeError;
import com.rigour.mall.usecase.trade.checkout.MiniOrderApprovals;
import com.rigour.mall.usecase.trade.checkout.MiniOrderApprovals.OrderApprovalChallenge;
import com.rigour.mall.usecase.trade.checkout.MiniOrderApprovals.OrderApprovalGrant;
import com.rigour.mall.usecase.trade.checkout.OrderIntention;
import com.rigour.mall.usecase.trade.checkout.PurchaseLine;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 小程序俱乐部账期订单负责人短信验证，服务端确定收信人，调用方不能指定手机号。 */
@RestController
@RequestMapping("/api/mini/v1/trade/order-approvals")
@Tag(name = "小程序订单")
@SecurityRequirement(name = "miniBearer")
@ApiResponse(responseCode = "403", description = "验证码无效、已使用或会员无采购资格")
@ApiResponse(responseCode = "404", description = "俱乐部或地址不存在、不可用")
@ApiResponse(responseCode = "409", description = "报价过期、订单已提交或采购条件变化")
@ApiResponse(responseCode = "429", description = "发送频率过高或本次挑战的验证次数已达上限")
class MiniOrderApprovalController {
    private final MiniOrderApprovals approvals;

    MiniOrderApprovalController(MiniOrderApprovals approvals) {
        this.approvals = approvals;
    }

    record SendOrderApproval(
            @Schema(description = "原预结算购买范围，赠品选择以报价凭据为准")
            @NotNull(message = "缺少原预结算信息") @Valid QuoteOrderRequest order,
            @Schema(description = "本次预结算返回的报价凭据")
            @NotBlank(message = "请重新预结算") @Size(max = 512, message = "预结算凭证过长") String quoteToken) {
        @Override
        public String toString() {
            return "SendOrderApproval[redacted]";
        }
    }

    record VerifyOrderApproval(
            @Schema(description = "与发起验证一致的原预结算购买范围")
            @NotNull(message = "缺少原预结算信息") @Valid QuoteOrderRequest order,
            @Schema(description = "发起验证时使用的预结算凭据")
            @NotBlank(message = "请重新预结算") @Size(max = 512, message = "预结算凭证过长") String quoteToken,
            @Schema(description = "最近一次成功发送返回的验证编号")
            @NotNull(message = "请先获取负责人验证码")
            @Pattern(regexp = "[a-f0-9]{32}", message = "验证编号格式无效") String challengeNo,
            @Schema(description = "负责人收到的数字验证码，长度取 codeLength，按字符串提交保留前导零")
            @NotNull(message = "请填写负责人验证码")
            @Pattern(regexp = "[0-9]{4,6}", message = "请填写正确的短信验证码") String code) {
        @Override
        public String toString() {
            return "VerifyOrderApproval[redacted]";
        }
    }

    @PostMapping(value = "/send", produces = "application/json")
    @Operation(operationId = "orderApprovalSend", summary = "俱乐部订单负责人验证码发送",
            description = "仅限俱乐部账期报价（含账期类货到付款）。现金不发码，返回 400。发往当前俱乐部负责人，同一报价冷却期内有有效挑战才返回原挑战，受理尚未确认返回 429 / 71000209，不代表已发送，重发成功后旧挑战失效。有效期以 expiresAt 为准。分钟模板剩余不足一分钟时需重新预结算。个人采购跳过此步骤。")
    @ApiResponse(responseCode = "200", useReturnTypeSchema = true, description = "返回有效挑战和脱敏接收号码")
    @ApiResponse(responseCode = "502", description = "负责人手机号达到短信日上限时返回 71000260，本次未发送。其他受理未确认时按 detail 提示，禁止自动重发")
    @ApiResponse(responseCode = "503", description = "短信通道尚未启用或配置不完整")
    OrderApprovalChallenge send(@AuthenticationPrincipal MiniBuyerPrincipal buyer, @Valid @RequestBody SendOrderApproval body) {
        return approvals.send(intent(buyer, body.order()), body.quoteToken());
    }

    @PostMapping(value = "/verify", produces = "application/json")
    @Operation(operationId = "orderApprovalVerify", summary = "俱乐部订单负责人验证码核验",
            description = "仅限账期。现金返回 400。复核当前会员、俱乐部、负责人和报价，核验通过后返回本次建单用的一次性授权。账期订单另需实际下单人签名。")
    @ApiResponse(responseCode = "200", useReturnTypeSchema = true, description = "验证成功，返回本次订单授权凭证")
    OrderApprovalGrant verify(@AuthenticationPrincipal MiniBuyerPrincipal buyer, @Valid @RequestBody VerifyOrderApproval body) {
        return approvals.verify(intent(buyer, body.order()), body.quoteToken(), body.challengeNo(), body.code());
    }

    private static OrderIntention intent(MiniBuyerPrincipal buyer, QuoteOrderRequest order) {
        return new OrderIntention(buyer.userId(), TradeRequestIds.club(order.clubId()),
                TradeRequestIds.positive(order.addressId(), "addressId", TradeError.ADDRESS_ID_INVALID),
                order.settlementMode(), order.termCode(), order.source(), order.items().stream()
                .map(item -> new PurchaseLine(item.offerId(), item.skuCode(), item.quantity())).toList());
    }
}
