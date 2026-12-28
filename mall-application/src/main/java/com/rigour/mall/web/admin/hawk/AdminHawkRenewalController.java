package com.rigour.mall.web.admin.hawk;

import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.usecase.hawk.HawkRenewals;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "鹰眼设备", description = "台球设备续约查询")
class AdminHawkRenewalController {
    private final HawkRenewals renewals;

    AdminHawkRenewalController(HawkRenewals renewals) {
        this.renewals = renewals;
    }

    record HawkRenewalFilters(
            @Schema(description = "俱乐部 ID") @Min(1) Integer clubId,
            @Schema(description = "俱乐部名称") @Size(max = 64) String clubName,
            @Schema(description = "设备 SN") @Size(max = 64) String sn,
            @Schema(description = "精确单号，同时返回明细") @Pattern(regexp = "DR[a-f0-9]{30}") String orderNo,
            @Schema(description = "来源") @Pattern(regexp = "MALL_MINI|BILLIARDS_MINI") String orderSource,
            @Schema(description = "支付状态") @Pattern(regexp = "UNPAID|PAID|CLOSED") String payStatus,
            @Schema(description = "生效状态") @Pattern(regexp = "PENDING|SUCCESS|ERROR") String fulfillStatus,
            @Schema(description = "起始下单日期") LocalDate fromDate,
            @Schema(description = "截止下单日期，含当天") LocalDate toDate,
            @Schema(description = "页码，默认 1") @Min(1) Integer pageNum,
            @Schema(description = "每页条数，默认 10") @Min(1) @Max(100) Integer pageSize) {
        HawkRenewalFilters {
            pageNum = pageNum == null ? 1 : pageNum;
            pageSize = pageSize == null ? 10 : pageSize;
        }
    }

    @GetMapping("/api/admin/v1/hawk/renewal-orders")
    @PreAuthorize("hasAuthority('hawkClubs.renewals')")
    @Operation(summary = "查询设备续约记录", description = "按来源和支付及生效状态筛选，按完整单号读取明细")
    @ApiResponse(responseCode = "200", description = "续约记录分页", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "筛选条件无效")
    @ApiResponse(responseCode = "403", description = "缺少续约查询权限")
    @ApiResponse(responseCode = "502", description = "台球服务响应异常")
    @ApiResponse(responseCode = "503", description = "未配置服务")
    HawkRenewals.AdminPage records(@Parameter(hidden = true) @RequestAttribute Actor actor,
                                   @Valid @ParameterObject HawkRenewalFilters filters) {
        return renewals.records(actor.access().id(), filters);
    }
}
