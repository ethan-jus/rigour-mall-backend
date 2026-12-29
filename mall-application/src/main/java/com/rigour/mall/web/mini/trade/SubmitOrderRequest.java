package com.rigour.mall.web.mini.trade;

import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.usecase.trade.checkout.CreditSignature;
import com.rigour.mall.usecase.trade.checkout.CheckoutSource;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

/** 首次提交与幂等重放的业务入参。 */
public record SubmitOrderRequest(
        @Schema(description = "所选俱乐部ID。仅一个俱乐部时可省略，多个必须明确选择。")
        @Pattern(regexp = "[1-9][0-9]{0,18}", message = "俱乐部编号无效，请重新选择俱乐部") String clubId,
        @Schema(description = "从当前采购主体地址选项原样回传 addressId，可选本人地址或所选俱乐部地址。")
        @NotNull(message = "请选择收货地址")
        @Pattern(regexp = "[1-9][0-9]{0,18}", message = "收货地址编号无效，请重新选择地址") String addressId,
        @Schema(description = "CASH 微信现金，CREDIT 俱乐部账期。")
        @NotNull(message = "请选择支付方式") OrderSettlementMode settlementMode,
        @Schema(description = "已启用支付档位编码，账期必填，现金省略。")
        @Pattern(regexp = "[A-Za-z0-9_-]{1,32}", message = "账期档位编码无效，请重新选择档位") String termCode,
        @Schema(description = "DIRECT 立即购买（默认），CART 购物车结算。")
        CheckoutSource source,
        @Schema(description = "结算明细，同一货架只能出现一次。")
        @NotEmpty(message = "请选择要结算的商品") @Size(max = 100, message = "一次最多结算 100 条商品明细")
        List<@NotNull(message = "商品明细不能为空") @Valid CheckoutItemRequest> items,
        @Schema(description = "预结算凭据，包含当次确认的赠品选择。")
        @NotBlank(message = "缺少预结算凭证，请重新预结算")
        @Size(max = 512, message = "预结算凭证过长，请重新预结算") String quoteToken,
        @Schema(description = "报价要求负责人确认时必填，必须与本次预结算绑定。")
        @Size(max = 512, message = "负责人验证凭证过长，请重新验证") String approvalToken,
        @Schema(description = "买家备注，最多 500 字。")
        @Size(max = 500, message = "买家备注不能超过 500 个字符") String buyerNote,
        @Schema(description = "账期必填。本人阅读确认后提交本次手签，现金不传。")
        @Valid CreditSignature creditSignature) {
    @Override public String toString() { return "SubmitOrderRequest[已隐藏]"; }
}
