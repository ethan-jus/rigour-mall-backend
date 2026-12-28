package com.rigour.mall.web.admin.supply;

import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.supply.api.Logistics;
import com.rigour.mall.supply.api.Logistics.Kind;
import com.rigour.mall.usecase.supply.TrackingAccess;
import com.rigour.mall.web.TrackingView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "物流跟踪")
@RequestMapping("/api/admin/v1/logistics/{kind}/{no}")
@PreAuthorize("hasAnyAuthority('orders','warehouseDetail','stockPlans','arrivals','orders.afterSale','warehouseDetail.afterSale')")
public class AdminTrackingController {
    private final TrackingAccess access;
    private final Logistics logistics;

    public AdminTrackingController(TrackingAccess access, Logistics logistics) {
        this.access = access;
        this.logistics = logistics;
    }

    @Operation(summary = "查询运单缓存轨迹", description = "按业务单据权限查询，不接受任意快递单号")
    @ApiResponse(responseCode = "200", description = "物流状态与倒序轨迹，暂无数据返回空节点", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "404", description = "单据不存在或不可见")
    @GetMapping
    TrackingView trace(@RequestAttribute Actor actor,
            @Parameter(description = "业务类型") @PathVariable Kind kind,
            @Parameter(description = "配送、调拨、采购发货或售后单号") @PathVariable String no,
            @Parameter(description = "订单详情和售后入口使用") @RequestParam(required = false) String orderNo,
            @Parameter(description = "仓库售后入口的仓库编号") @RequestParam(required = false) Long warehouseId,
            @Parameter(description = "采购详情所属计划编号") @RequestParam(required = false) Long planId,
            @Parameter(description = "是否到货情况入口") @RequestParam(defaultValue = "false") boolean arrivals,
            @Parameter(description = "换货补发明细编号") @RequestParam(defaultValue = "0") long itemId) {
        return TrackingView.of(logistics.trace(access.admin(actor, kind, no, orderNo, warehouseId, planId, arrivals, itemId)));
    }

    @Operation(summary = "刷新物流或重试订阅", description = "按业务单据权限查询，不接受任意快递单号")
    @ApiResponse(responseCode = "200", description = "物流状态与倒序轨迹，暂无数据返回空节点", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "404", description = "单据不存在或不可见")
    @ApiResponse(responseCode = "409", description = "十分钟内重复刷新")
    @PostMapping
    TrackingView refresh(@RequestAttribute Actor actor,
            @Parameter(description = "业务类型") @PathVariable Kind kind,
            @Parameter(description = "配送、调拨、采购发货或售后单号") @PathVariable String no,
            @Parameter(description = "订单详情和售后入口使用") @RequestParam(required = false) String orderNo,
            @Parameter(description = "仓库售后入口的仓库编号") @RequestParam(required = false) Long warehouseId,
            @Parameter(description = "采购详情所属计划编号") @RequestParam(required = false) Long planId,
            @Parameter(description = "是否到货情况入口") @RequestParam(defaultValue = "false") boolean arrivals,
            @Parameter(description = "换货补发明细编号") @RequestParam(defaultValue = "0") long itemId) {
        return TrackingView.of(logistics.refresh(access.admin(actor, kind, no, orderNo, warehouseId, planId, arrivals, itemId)));
    }
}
