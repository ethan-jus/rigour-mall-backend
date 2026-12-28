package com.rigour.mall.web.mini.trade;

import com.rigour.mall.config.MiniBuyerPrincipal;
import com.rigour.mall.usecase.aftersale.AfterSaleAccess;
import com.rigour.mall.usecase.trade.MiniMemberOrders;
import com.rigour.mall.supply.api.Logistics;
import com.rigour.mall.supply.api.Logistics.Kind;
import com.rigour.mall.usecase.supply.TrackingAccess;
import com.rigour.mall.web.TrackingView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "会员物流跟踪")
@PreAuthorize("isAuthenticated()")
public class MiniTrackingController {
    private final TrackingAccess access;
    private final Logistics logistics;
    private final MiniMemberOrders orders;

    public MiniTrackingController(TrackingAccess access, Logistics logistics, MiniMemberOrders orders) {
        this.access = access;
        this.logistics = logistics;
        this.orders = orders;
    }

    @Operation(summary = "查询本人配送批次轨迹", description = "从订单物流列表选择包裹，不含内部调拨")
    @ApiResponse(responseCode = "200", description = "物流状态与倒序轨迹，暂无数据返回空节点", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "404", description = "单据不存在或不可见")
    @GetMapping("/api/mini/v1/trade/orders/{orderNo}/logistics/{shipmentNo}")
    TrackingView shipment(@AuthenticationPrincipal MiniBuyerPrincipal buyer,
            @Parameter(description = "本人订单号") @PathVariable String orderNo,
            @Parameter(description = "配送批次号") @PathVariable String shipmentNo) {
        orders.requireOwnShipment(buyer.userId(), orderNo, shipmentNo);
        return TrackingView.of(logistics.trace(new Logistics.Parcel(Kind.CUSTOMER, shipmentNo, 0)));
    }

    @Operation(summary = "查询本人售后物流", description = "按售后历史中的寄回或补发记录查询")
    @ApiResponse(responseCode = "200", description = "物流状态与倒序轨迹，暂无数据返回空节点", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "404", description = "单据不存在或不可见")
    @GetMapping("/api/mini/v1/orders/{orderNo}/after-sales/{no}/logistics")
    TrackingView afterSale(@AuthenticationPrincipal MiniBuyerPrincipal buyer,
            @Parameter(description = "本人订单号") @PathVariable String orderNo,
            @Parameter(description = "售后单号") @PathVariable String no,
            @Parameter(description = "寄回 RETURN_SHIP，补发 EXCHANGE_SHIP") @RequestParam Kind kind,
            @Parameter(description = "补发明细编号，寄回无需填写") @RequestParam(defaultValue = "0") long itemId) {
        return TrackingView.of(logistics.trace(access.afterSale(AfterSaleAccess.buyer(buyer.userId()), orderNo, no, kind, itemId)));
    }
}
