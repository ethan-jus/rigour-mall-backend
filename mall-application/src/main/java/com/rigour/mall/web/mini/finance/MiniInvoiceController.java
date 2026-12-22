package com.rigour.mall.web.mini.finance;

import com.rigour.mall.config.MiniBuyerPrincipal;
import com.rigour.mall.finance.api.invoice.InvoiceMutation;
import com.rigour.mall.finance.api.invoice.InvoiceProfile;
import com.rigour.mall.usecase.finance.InvoiceCommands;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/** 小程序申请人的身份从已认证会话取得。 */
@RestController
@Tag(name = "小程序开票申请")
@ApiResponse(responseCode = "400", description = "字段、筛选或附件无效")
@ApiResponse(responseCode = "401", description = "登录会话无效")
@ApiResponse(responseCode = "403", description = "未授予对应业务权限")
@ApiResponse(responseCode = "404", description = "单据不存在或不在可见范围内")
@ApiResponse(responseCode = "409", description = "账款、版本或请求重放冲突")
public class MiniInvoiceController {
    private final InvoiceCommands commands;

    MiniInvoiceController(InvoiceCommands commands) {
        this.commands = commands;
    }

    @PostMapping("/api/mini/v1/finance/invoices")
    @ApiResponse(responseCode = "200", description = "请求成功", useReturnTypeSchema = true)
    @Operation(operationId = "miniInvoiceApply", summary = "会员订单开票申请",
            description = "每张发票只能关联一个订单，请分开申请。现金订单按微信到账流水自动核销，账期订单需财务确认全额收款。全部签收且无进行中售后、仍有可开金额时可申请。同一提交凭证重试须保持请求内容一致。")
    public InvoiceMutation apply(@AuthenticationPrincipal MiniBuyerPrincipal buyer,
                                 @RequestHeader("Idempotency-Key") String key, @RequestBody InvoiceApplication body) {
        return commands.apply(buyer.userId(), key, body.orderNos(), new InvoiceProfile(body.title(), body.taxNo(),
                body.receiveEmail(), body.invoiceType(), null));
    }
}
