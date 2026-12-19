package com.rigour.mall.web.mini.trade;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.rigour.mall.config.MiniBuyerPrincipal;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.usecase.aftersale.AfterSaleForms;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Selection;
import com.rigour.mall.usecase.finance.returns.BuyerReturns;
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
import tools.jackson.databind.annotation.JsonDeserialize;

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

    /** 仅接收本人签收明细编号及正整数退货数量。金额、业务主键和审核状态均由服务端确定。 */
    @Schema(additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
    record RefundSelection(
            @Schema(type = "string", description = "签收明细 ID，以字符串传输") @Positive long receiptId,
            @JsonDeserialize(using = OrderQuantityDeserializer.class) @NotNull @Positive Integer quantity) {
        @JsonAnySetter
        void unknown(String name, Object value) {
            throw BizException.badRequest(name, "退款明细只允许提交签收明细编号和退货数量");
        }

        Selection selection() {
            return new Selection(receiptId, quantity);
        }
    }

    @Schema(additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
    record RefundEstimateRequest(@NotNull @Size(min = 1, max = 100)
                                 List<@NotNull @Valid RefundSelection> items) {
        @JsonAnySetter
        void unknown(String name, Object value) {
            throw BizException.badRequest(name, "只需提交签收明细和数量");
        }
    }

    @Schema(additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
    record RefundRequest(@NotBlank @Size(max = 32) String reason, @Size(max = 500) String description,
                         @NotNull @Size(min = 1, max = 100) List<@NotNull @Valid RefundSelection> items,
                         @NotNull @Size(max = 10) List<@NotNull @Positive Long> fileIds) {
        @JsonAnySetter
        void unknown(String name, Object value) {
            throw BizException.badRequest(name, "无需提交退款金额、编号或审核结果");
        }
    }

    @PostMapping("/estimate")
    @Operation(summary = "试算订单退款金额（申请退款页）", operationId = "estimateOrderRefund")
    BuyerReturns.Quote estimate(@AuthenticationPrincipal MiniBuyerPrincipal buyer, @PathVariable String orderNo,
                                @Valid @RequestBody RefundEstimateRequest body) {
        return returns.estimate(buyer.userId(), orderNo, body.items().stream().map(RefundSelection::selection).toList());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "提交订单退货退款申请", operationId = "applyOrderRefund")
    AfterSaleForms.Result apply(@AuthenticationPrincipal MiniBuyerPrincipal buyer, @PathVariable String orderNo,
            @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 64) String key, @Valid @RequestBody RefundRequest body) {
        return returns.apply(buyer.userId(), orderNo, key, new AfterSaleForms.Apply(AfterSaleForms.Type.RETURN_REFUND,
                body.reason(), body.description(), body.items().stream().map(RefundSelection::selection).toList(), body.fileIds()));
    }

    @GetMapping
    @Operation(summary = "查询订单退款进度（订单详情页）", operationId = "getOrderRefunds")
    List<BuyerReturns.Progress> list(@AuthenticationPrincipal MiniBuyerPrincipal buyer, @PathVariable String orderNo) {
        return returns.progress(buyer.userId(), orderNo);
    }
}
