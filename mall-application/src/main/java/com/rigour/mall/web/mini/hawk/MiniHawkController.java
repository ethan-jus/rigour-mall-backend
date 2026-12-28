package com.rigour.mall.web.mini.hawk;

import com.rigour.mall.config.MiniBuyerPrincipal;
import com.rigour.mall.hawk.api.HawkDashboard.Club;
import com.rigour.mall.hawk.api.HawkDashboard.Device;
import com.rigour.mall.usecase.hawk.MemberHawkQueries;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 小程序鹰眼只读展示：按当前登录会员的已核验手机号查询台球系统中其有效管理的俱乐部与当前设备。
 * 不提供会员个人活动记录，续约由独立接口办理。
 */
@RestController
@RequestMapping("/api/mini/v1/hawk")
@Tag(name = "小程序鹰眼", description = "会员只读查看自己有效管理的台球俱乐部与设备台账")
@SecurityRequirement(name = "miniBearer")
class MiniHawkController {
    private final MemberHawkQueries queries;

    MiniHawkController(MemberHawkQueries queries) {
        this.queries = queries;
    }

    record ManagedClub(String clubId, String clubName, String province, String city, long deviceCount,
                       long purchaseCount, long rentCount, long onlineCount, long unknownOwnershipCount) {
        static ManagedClub from(Club club) {
            return new ManagedClub(club.clubId(), club.clubName(), club.province(), club.city(),
                    club.deviceCount(), club.purchaseCount(), club.rentCount(), club.onlineCount(),
                    club.unknownOwnershipCount());
        }
    }

    record ManagedClubPage(List<ManagedClub> items, long total, int page, int size) {}

    record ManagedDevice(String clubId, String deviceId, String sn, String deviceName, String site,
                         Integer status, OffsetDateTime lastOnlineTime, Long onlineSeconds,
                         Integer cooperationType, LocalDate startDate, LocalDate endDate,
                         boolean contractNeedsReview,
                         @io.swagger.v3.oas.annotations.media.Schema(description = "初筛可申请续约，最终以报价为准")
                         boolean canRenew,
                         @io.swagger.v3.oas.annotations.media.Schema(description = "不可续约原因，可申请时为空")
                         String renewalBlockReason) {
        static ManagedDevice from(Device device) {
            String reason = null;
            if (Integer.valueOf(0).equals(device.cooperationType())) {
                reason = "采购设备无需续租";
            } else if (device.contractNeedsReview() || device.endDate() == null
                    || (!Integer.valueOf(1).equals(device.cooperationType())
                    && !Integer.valueOf(2).equals(device.cooperationType()))) {
                reason = "租赁合同待核实";
            }
            return new ManagedDevice(device.clubId(), device.deviceId(), device.sn(), device.deviceName(),
                    device.site(), device.status(), device.lastOnlineTime(), device.onlineSeconds(),
                    device.cooperationType(), device.startDate(), device.endDate(), device.contractNeedsReview(),
                    reason == null, reason);
        }
    }

    record ManagedDevicePage(List<ManagedDevice> items, long total, int page, int size) {}

    @GetMapping("/clubs")
    @Operation(operationId = "miniHawkClubs", summary = "查询我管理的台球俱乐部",
            description = "按当前会员已核验手机号返回台球系统中其有效管理的俱乐部及当前设备汇总；无匹配时返回空列表。")
    @ApiResponse(responseCode = "200", description = "会员有效管理的俱乐部分页")
    @ApiResponse(responseCode = "401", description = "会员未登录或会话失效")
    @ApiResponse(responseCode = "403", description = "会员未核验手机号（77000001）")
    @ApiResponse(responseCode = "502", description = "台球服务查询失败或响应与协议不符")
    @ApiResponse(responseCode = "503", description = "鹰眼服务配置不可用")
    ManagedClubPage clubs(@Parameter(hidden = true) @AuthenticationPrincipal MiniBuyerPrincipal buyer,
                          @RequestParam(defaultValue = "1") int page,
                          @RequestParam(defaultValue = "20") int size) {
        var result = queries.clubs(buyer.userId(), page, size);
        return new ManagedClubPage(result.items().stream().map(ManagedClub::from).toList(),
                result.total(), result.page(), result.size());
    }

    @GetMapping("/clubs/{clubId}/devices")
    @Operation(operationId = "miniHawkClubDevices", summary = "查询我管理的俱乐部设备",
            description = "仅返回当前会员有效管理俱乐部的当前设备台账；俱乐部不存在或无权查看统一返回未找到。")
    @ApiResponse(responseCode = "200", description = "俱乐部当前设备分页")
    @ApiResponse(responseCode = "400", description = "俱乐部 ID 或分页、筛选参数无效")
    @ApiResponse(responseCode = "401", description = "会员未登录或会话失效")
    @ApiResponse(responseCode = "403", description = "会员未核验手机号（77000001）")
    @ApiResponse(responseCode = "404", description = "俱乐部不存在或不在会员管理范围（77000002）")
    @ApiResponse(responseCode = "502", description = "台球服务查询失败或响应与协议不符")
    @ApiResponse(responseCode = "503", description = "鹰眼服务配置不可用")
    ManagedDevicePage devices(@Parameter(hidden = true) @AuthenticationPrincipal MiniBuyerPrincipal buyer,
                              @Parameter(description = "台球俱乐部 ID，十进制字符串") @PathVariable String clubId,
                              @Parameter(description = "设备名称或 SN 筛选词") @RequestParam(required = false) String keyword,
                              @Parameter(description = "全部 all、采购 purchase、租用 rent、售后 afterSale")
                              @RequestParam(required = false) String tab,
                              @RequestParam(defaultValue = "1") int page,
                              @RequestParam(defaultValue = "20") int size) {
        var result = queries.devices(buyer.userId(), clubId, keyword, tab, null, page, size);
        return new ManagedDevicePage(result.items().stream().map(ManagedDevice::from).toList(),
                result.total(), result.page(), result.size());
    }

    @GetMapping("/clubs/{clubId}/devices/{deviceId}")
    @Operation(summary = "查询本人管理的单台设备", description = "核对俱乐部归属并返回租用期限和续约资格")
    @ApiResponse(responseCode = "200", description = "当前设备台账", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "404", description = "设备或俱乐部不存在或无权查看")
    ManagedDevice device(@Parameter(hidden = true) @AuthenticationPrincipal MiniBuyerPrincipal buyer,
                         @Parameter(description = "俱乐部 ID") @PathVariable String clubId,
                         @Parameter(description = "设备 ID") @PathVariable String deviceId) {
        var result = queries.devices(buyer.userId(), clubId, null, null, deviceId, 1, 1);
        if (result.items().isEmpty()) {
            throw com.rigour.mall.foundation.BizException.notFound("设备不存在或无权查看");
        }
        return ManagedDevice.from(result.items().getFirst());
    }
}
