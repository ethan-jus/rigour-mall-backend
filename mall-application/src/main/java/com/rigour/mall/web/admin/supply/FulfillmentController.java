package com.rigour.mall.web.admin.supply;

import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.supply.api.WarehouseFulfillment.AcceptanceForm;
import com.rigour.mall.supply.api.WarehouseFulfillment.Counted;
import com.rigour.mall.supply.api.WarehouseFulfillment.Dispatch;
import com.rigour.mall.supply.api.WarehouseFulfillment.FulfillmentTask;
import com.rigour.mall.supply.api.WarehouseFulfillment.TaskFilter;
import com.rigour.mall.usecase.supply.CustomerShipments;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "仓库订单履约")
@RequestMapping("/api/admin/v1/supply/warehouses/{id}/fulfillment-tasks")
@ApiResponse(responseCode = "404", description = "仓库或任务不在授权范围内")
class FulfillmentController {
    @Schema(name = "CustomerDispatch", description = "本仓备齐后可先行快递出库，数量来自本仓已预占的成交行")
    record Body(@NotBlank @Pattern(regexp = "[!-~]{1,128}") String requestKey,
                @NotNull @Min(1) Long version, @NotBlank @Size(max = 100) String carrierName,
                @NotBlank @Size(max = 64) String trackingNo,
                @Schema(description = "顺丰、中通面单电话尾号，选填，省略时使用默认联系电话", example = "0123")
                @Pattern(regexp = "[0-9]{4}") String phoneTail) {}

    record ShippedBatch(String shipmentNo) {}

    record CustomerAcceptanceLine(@NotBlank @Pattern(regexp = "SALE|GIFT") String itemKind,
                                  @NotBlank @Pattern(regexp = "[1-9][0-9]{0,18}") @Max(Long.MAX_VALUE) String lineId,
                                  @NotNull @Min(0) Integer acceptedQty, @NotNull @Min(0) Integer rejectedQty) {}

    @Schema(description = "员工凭客户签收单或有效物流回单登记，所有实购和赠品行均须核清")
    record CustomerAcceptance(@NotBlank @Pattern(regexp = "[!-~]{1,128}") String requestKey,
                              @NotNull @Min(1) Long version, @NotBlank @Size(max = 32) String shipmentNo,
                              @NotNull Instant acceptedAt,
                              @NotNull @Size(min = 1, max = 10) List<@NotBlank @Pattern(
                                      regexp = "[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}") String> proofKeys,
                              @NotNull @Size(min = 1) List<@NotNull @Valid CustomerAcceptanceLine> lines) {}

    record AcceptedBatch(String acceptanceNo) {}

    private final CustomerShipments shipments;

    FulfillmentController(CustomerShipments shipments) {
        this.shipments = shipments;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('warehouseDetail')")
    @Operation(summary = "查询本仓预占、缺口、加急备货和配送",
            description = "keyword 模糊匹配订单、任务、配送批次或运单号。taskNo 和 shipmentNo 精确定位。"
                    + "同一任务可按批次返回多条，shippedQty 为任务行累计实发，签收只使用 batchShippedQty 大于零的行。"
                    + "PENDING_ACCEPTANCE 限于配送状态允许且仓库、交易均未登记签收的批次，办理仍以 canAccept 为准。"
                    + "tradeReceiptStatus 仅在交易回执阻止本仓登记时返回 ACCEPTED（正常签收）或 EXCEPTION（差异或缺明细），"
                    + "为空时不能推断签收状态。")
    @ApiResponse(responseCode = "200", description = "本仓履约任务分页，签收权限与批次状态按当前员工计算")
    PageResponse<FulfillmentTask> list(@RequestAttribute Actor actor, @PathVariable long id,
                                       @RequestParam(required = false) @Size(max = 128) String keyword,
                                       @RequestParam(required = false) @Size(max = 32) String taskNo,
                                       @RequestParam(required = false) @Size(max = 32) String shipmentNo,
                                       @RequestParam(required = false)
                                       @Pattern(regexp = "WAITING_STOCK|READY_TO_SHIP|SHIPPED|PENDING_ACCEPTANCE|") String stage,
                                       @RequestParam(defaultValue = "1") int page,
                                       @RequestParam(defaultValue = "20") int size) {
        return shipments.tasks(actor, id, new TaskFilter(keyword, taskNo, shipmentNo, stage), page, size);
    }

    @PostMapping("/{taskNo}/shipments")
    @PreAuthorize("hasAuthority('warehouseDetail') and hasAuthority('warehouseDetail.ship')")
    @Operation(summary = "确认本仓客户快递出库，重试沿用请求键和原参数")
    @ApiResponse(responseCode = "409", description = "本仓未备齐、重复办理、版本冲突或交易不允许")
    @ResponseStatus(HttpStatus.CREATED)
    ShippedBatch ship(@RequestAttribute Actor actor, @PathVariable long id, @PathVariable String taskNo,
                      @Valid @RequestBody Body body) {
        var form = new Dispatch(body.requestKey(), body.version(), body.carrierName().strip(),
                body.trackingNo().strip(), body.phoneTail());
        return new ShippedBatch(shipments.ship(actor, id, taskNo, form));
    }

    @PostMapping("/{taskNo}/acceptances")
    @PreAuthorize("hasAuthority('warehouseDetail') and hasAuthority('warehouseDetail.accept')")
    @Operation(summary = "按配送批次一次登记客户签收，实签与拒收之和必须逐行等于实发")
    @ApiResponse(responseCode = "400", description = "数量、时间或签收凭证无效")
    @ApiResponse(responseCode = "409", description = "交易未接入、已签收、批次或版本冲突")
    @ResponseStatus(HttpStatus.CREATED)
    AcceptedBatch accept(@RequestAttribute Actor actor, @PathVariable long id, @PathVariable String taskNo,
                         @Valid @RequestBody CustomerAcceptance body) {
        var lines = body.lines().stream().map(l -> new Counted(l.itemKind(), Long.parseLong(l.lineId()),
                l.acceptedQty(), l.rejectedQty())).toList();
        var form = new AcceptanceForm(body.requestKey(), body.version(), body.shipmentNo(), body.acceptedAt(),
                body.proofKeys(), lines);
        return new AcceptedBatch(shipments.accept(actor, id, taskNo, form));
    }
}
