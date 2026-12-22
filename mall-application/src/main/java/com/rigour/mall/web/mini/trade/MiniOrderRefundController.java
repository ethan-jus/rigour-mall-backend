package com.rigour.mall.web.mini.trade;

import com.rigour.mall.config.MiniBuyerPrincipal;
import com.rigour.mall.trade.api.TradeError;
import com.rigour.mall.usecase.aftersale.AfterSaleForms;
import com.rigour.mall.usecase.finance.returns.BuyerReturns;
import com.rigour.mall.web.BusinessForm;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 小程序本人订单退货退款。只读金额与提交申请分离，资金确认接口不对客户端开放。 */
@RestController
@RequestMapping(value = "/api/mini/v1/trade/orders/{orderNo}/refunds", produces = "application/json")
@Tag(name = "小程序/我的订单")
@SecurityRequirement(name = "miniBearer")
class MiniOrderRefundController {
    private final BuyerReturns returns;

    MiniOrderRefundController(BuyerReturns returns) {
        this.returns = returns;
    }

    @Schema(additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
    static final class RefundEstimateRequest extends BusinessForm {
        @NotNull(message = "请选择需要退货的商品")
        @Size(min = 1, max = 100, message = "每次请选择 1 至 100 条退货明细")
        public List<@NotNull(message = "退货明细不能为空") @Valid RefundSelection> items;
    }

    @Schema(additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
    static final class RefundRequest extends BusinessForm {
        @NotBlank(message = "请填写退货原因") @Size(max = 32, message = "退货原因不能超过 32 个字符")
        public String reason;
        @Size(max = 500, message = "退货说明不能超过 500 个字符")
        public String description;
        @NotNull(message = "请选择需要退货的商品")
        @Size(min = 1, max = 100, message = "每次请选择 1 至 100 条退货明细")
        public List<@NotNull(message = "退货明细不能为空") @Valid RefundSelection> items;
        @NotNull(message = "请上传退货凭证照片")
        @Size(min = 1, max = 10, message = "请上传 1 至 10 张不同的退货凭证照片")
        public List<@NotNull(message = "退货凭证照片编号不能为空")
                @Positive(message = "退货凭证照片编号无效，请重新上传") Long> fileIds;
    }

    @PostMapping("/estimate")
    @Operation(summary = "试算订单退款金额（申请退款页）", operationId = "estimateOrderRefund")
    BuyerReturns.Quote estimate(@AuthenticationPrincipal MiniBuyerPrincipal buyer, @PathVariable String orderNo,
                                @Valid @RequestBody RefundEstimateRequest body) {
        body.checkFields(TradeError.RETURN_LINES_ONLY);
        return returns.estimate(buyer.userId(), orderNo, body.items.stream().map(RefundSelection::selection).toList());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "提交订单退货退款申请", operationId = "applyOrderRefund")
    AfterSaleForms.Result apply(@AuthenticationPrincipal MiniBuyerPrincipal buyer, @PathVariable String orderNo,
            @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 64) String key, @Valid @RequestBody RefundRequest body) {
        body.checkFields(TradeError.RETURN_READ_ONLY_FIELDS);
        if (body.fileIds.stream().distinct().count() != body.fileIds.size()) {
            throw TradeError.RETURN_PHOTO_DUPLICATE.field("fileIds");
        }
        return returns.apply(buyer.userId(), orderNo, key, new AfterSaleForms.Apply(AfterSaleForms.Type.RETURN_REFUND,
                body.reason, body.description, body.items.stream().map(RefundSelection::selection).toList(), body.fileIds));
    }

    @GetMapping
    @Operation(summary = "查询订单退款进度（订单详情页）", operationId = "getOrderRefunds")
    List<BuyerReturns.Progress> list(@AuthenticationPrincipal MiniBuyerPrincipal buyer, @PathVariable String orderNo) {
        return returns.progress(buyer.userId(), orderNo);
    }
}
