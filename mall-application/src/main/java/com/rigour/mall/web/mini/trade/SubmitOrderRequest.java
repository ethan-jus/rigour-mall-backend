package com.rigour.mall.web.mini.trade;

import com.rigour.mall.trade.api.OrderSettlementMode;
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
        @Pattern(regexp = "[1-9][0-9]{0,18}") String clubId,
        @Schema(description = "本人的收货地址 ID，俱乐部采购传该俱乐部的地址 ID。")
        @NotNull @Pattern(regexp = "[1-9][0-9]{0,18}") String addressId,
        @Schema(description = "CASH 微信现金，CREDIT 俱乐部账期。")
        @NotNull OrderSettlementMode settlementMode,
        @Schema(description = "已启用支付档位编码，账期必填，现金省略。")
        @Pattern(regexp = "[A-Za-z0-9_-]{1,32}") String termCode,
        @Schema(description = "DIRECT 立即购买（默认），CART 采购单结算。")
        CheckoutSource source,
        @Schema(description = "结算明细，同一货架只能出现一次。")
        @NotEmpty @Size(max = 100) List<@NotNull @Valid CheckoutItemRequest> items,
        @Schema(description = "预结算凭据，包含当次确认的赠品选择。")
        @NotBlank @Size(max = 512) String quoteToken,
        @Schema(description = "报价要求负责人确认时必填，必须与本次预结算绑定。")
        @Size(max = 512) String approvalToken,
        @Schema(description = "买家备注，最多 500 字。")
        @Size(max = 500) String buyerNote) {}
