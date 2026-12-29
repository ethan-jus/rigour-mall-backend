package com.rigour.mall.web.admin.supply;

import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.supply.api.Logistics;
import com.rigour.mall.supply.api.Logistics.Kind;
import com.rigour.mall.usecase.supply.TrackingAccess;
import com.rigour.mall.web.TrackingView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Instant;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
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

    record PhoneCorrection(
            @Schema(description = "面单寄件或收件电话末四位，仅用于缺失或校验失败的顺丰、中通运单",
                    pattern = "^[0-9]{4}$", example = "0123", requiredMode = Schema.RequiredMode.REQUIRED)
            String phoneTail) {}

    record AdminTrace(
            @Schema(description = "订阅状态") String subscription,
            @Schema(description = "承运商物流状态") String state,
            @Schema(description = "最后成功同步时间，UTC") Instant syncedAt,
            @Schema(description = "承运商签收时间，UTC") Instant signedAt,
            @Schema(description = "承运商轨迹，时间倒序") List<TrackingView.TrackingNode> nodes,
            @Schema(description = "失败或未支持提示") String message,
            @Schema(description = "是否允许补录面单电话后四位") boolean canCorrectPhone,
            @Schema(description = "配送批次发货时间，UTC") Instant shippedAt,
            @Schema(description = "本配送批次回执时间，UTC，异常时需核实") Instant acceptedAt,
            @Schema(description = "本批次回执是否需要核实") boolean needsCheck,
            @Schema(description = "整单完成时间，UTC，不代表本批次实签") Instant completedAt) {}

    private AdminTrace view(Logistics.Parcel parcel, Logistics.Trace trace) {
        var progress = access.progress(parcel);
        return new AdminTrace(trace.subscription(), trace.state(), trace.syncedAt(), trace.signedAt(),
                TrackingView.of(trace).nodes(), trace.message(), trace.canCorrectPhone(),
                progress == null ? null : progress.shippedAt(),
                progress == null ? null : progress.acceptedAt(), progress != null && progress.needsCheck(),
                progress == null ? null : progress.completedAt());
    }

    @Operation(summary = "查询运单缓存轨迹", description = "按业务单据权限查询，不接受任意快递单号")
    @ApiResponse(responseCode = "200", description = "物流状态与倒序轨迹，暂无数据返回空节点", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "404", description = "单据不存在或不可见")
    @GetMapping
    AdminTrace trace(@RequestAttribute Actor actor,
            @Parameter(description = "业务类型") @PathVariable Kind kind,
            @Parameter(description = "配送、调拨、采购发货或售后单号") @PathVariable String no,
            @Parameter(description = "订单详情和售后入口使用") @RequestParam(required = false) String orderNo,
            @Parameter(description = "仓库售后入口的仓库编号") @RequestParam(required = false) Long warehouseId,
            @Parameter(description = "采购详情所属计划编号") @RequestParam(required = false) Long planId,
            @Parameter(description = "是否到货情况入口") @RequestParam(defaultValue = "false") boolean arrivals,
            @Parameter(description = "换货补发明细编号") @RequestParam(defaultValue = "0") long itemId) {
        var parcel = access.admin(actor, kind, no, orderNo, warehouseId, planId, arrivals, itemId);
        return view(parcel, logistics.trace(parcel));
    }

    @Operation(summary = "刷新物流或重试订阅", description = "按单据权限刷新，缺少或校验失败时可提交尾号实时查询。仅查询成功后保存至运单")
    @ApiResponse(responseCode = "200", description = "物流状态与倒序轨迹，暂无数据返回空节点", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "404", description = "单据不存在或不可见")
    @ApiResponse(responseCode = "400", description = "尾号必须为四位数字")
    @ApiResponse(responseCode = "409", description = "十分钟内重复刷新、当前不可补录或补查失败")
    @PostMapping
    AdminTrace refresh(@RequestAttribute Actor actor,
            @Parameter(description = "业务类型") @PathVariable Kind kind,
            @Parameter(description = "配送、调拨、采购发货或售后单号") @PathVariable String no,
            @Parameter(description = "订单详情和售后入口使用") @RequestParam(required = false) String orderNo,
            @Parameter(description = "仓库售后入口的仓库编号") @RequestParam(required = false) Long warehouseId,
            @Parameter(description = "采购详情所属计划编号") @RequestParam(required = false) Long planId,
            @Parameter(description = "是否到货情况入口") @RequestParam(defaultValue = "false") boolean arrivals,
            @Parameter(description = "换货补发明细编号") @RequestParam(defaultValue = "0") long itemId,
            @RequestBody(required = false) PhoneCorrection correction) {
        var parcel = access.admin(actor, kind, no, orderNo, warehouseId, planId, arrivals, itemId);
        return view(parcel, correction == null ? logistics.refresh(parcel)
                : logistics.correctPhone(parcel, correction.phoneTail()));
    }
}
