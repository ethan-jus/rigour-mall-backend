package com.rigour.mall.web.callback;

import com.rigour.mall.supply.api.Logistics;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "快递100物流回调")
class Kuaidi100Controller {
    private final Logistics logistics;

    Kuaidi100Controller(Logistics logistics) {
        this.logistics = logistics;
    }

    record Ack(@Schema(description = "本次回调是否接收") boolean result,
               @Schema(description = "快递100回执码") String returnCode,
               @Schema(description = "回执说明") String message) {}

    @Operation(summary = "接收快递100轨迹推送", description = "匿名表单回调，按运单验签，签收仅更新物流缓存")
    @ApiResponse(responseCode = "200", description = "成功返回200，校验失败返回业务码500", useReturnTypeSchema = true)
    @PostMapping(value = "/api/callback/v1/kuaidi100/tracking", consumes = "application/x-www-form-urlencoded")
    Ack callback(@Parameter(description = "订阅回调标识") @RequestParam long id,
                 @Parameter(description = "原始推送参数") @RequestParam String param,
                 @Parameter(description = "推送签名") @RequestParam String sign) {
        return logistics.callback(id, param, sign) ? new Ack(true, "200", "成功") : new Ack(false, "500", "校验失败");
    }
}
