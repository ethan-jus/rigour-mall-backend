package com.rigour.mall.web.admin.hawk;

import static com.rigour.mall.foundation.tabular.ExportColumns.column;

import com.rigour.mall.foundation.tabular.ExportColumns;
import com.rigour.mall.hawk.api.HawkDashboard;
import com.rigour.mall.hawk.api.HawkDashboard.ClubFilter;
import com.rigour.mall.hawk.api.HawkDashboard.UserFilter;
import com.rigour.mall.hawk.api.HawkDashboard.Player;
import com.rigour.mall.hawk.api.HawkDashboard.Renewal;
import com.rigour.mall.hawk.api.HawkDashboard.StatusEvent;
import com.rigour.mall.hawk.api.HawkDashboard.Activity;
import com.rigour.mall.hawk.api.HawkDashboard.Club;
import com.rigour.mall.hawk.api.HawkDashboard.HawkClubSummary;
import com.rigour.mall.hawk.api.HawkDashboard.Device;
import com.rigour.mall.hawk.api.HawkDashboard.Mode;
import com.rigour.mall.hawk.api.HawkDashboard.Page;
import com.rigour.mall.hawk.api.HawkDashboard.User;
import com.rigour.mall.hawk.api.HawkDashboard.HawkUserSummary;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.web.admin.CsvExport;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.LocalDate;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "鹰眼设备", description = "后台独立授权的台球俱乐部、设备和已结束活动查询")
@ApiResponse(responseCode = "400", description = "筛选、分页、查询对象组合无效或导出超过 5000 条")
@ApiResponse(responseCode = "403", description = "缺少对应页面或导出权限")
@ApiResponse(responseCode = "502", description = "台球查询失败或响应异常")
@ApiResponse(responseCode = "503", description = "鹰眼服务配置不可用")
@RestController
@RequestMapping("/api/admin/v1/hawk")
public class AdminHawkController {
    private static final DateTimeFormatter DISPLAY_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(ZoneId.of("Asia/Shanghai"));
    private final HawkDashboard hawk;
    private final StaffPlatform staff;

    public AdminHawkController(HawkDashboard hawk, StaffPlatform staff) {
        this.hawk = hawk;
        this.staff = staff;
    }

    @Operation(summary = "查询台球俱乐部及当前设备汇总，含零设备店")
    @ApiResponse(responseCode = "200", description = "俱乐部分页与筛选汇总", useReturnTypeSchema = true)
    @GetMapping("/clubs")
    @PreAuthorize("hasAuthority('hawkClubs')")
    public Page<Club, HawkClubSummary> clubs(
            @Parameter(hidden = true) @RequestAttribute Actor actor,
            @Parameter(description = "省或市") @RequestParam(required = false) String region,
            @Parameter(description = "有设备 YES、无设备 NO") @RequestParam(required = false) String hasDevices,
            @Parameter(description = "当前设备名称或SN") @RequestParam(required = false) String device,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return hawk.clubs(actor.access().id(), keyword,
                new ClubFilter(region, hasDevices, device), page, size, false);
    }

    @Operation(summary = "查询店内当前设备、最新租购台账和在线上报值")
    @ApiResponse(responseCode = "200", description = "俱乐部当前设备分页", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "404", description = "俱乐部不存在")
    @GetMapping("/devices")
    @PreAuthorize("hasAuthority('hawkClubs')")
    public Page<Device, Void> devices(
            @Parameter(hidden = true) @RequestAttribute Actor actor, @RequestParam String clubId,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return hawk.devices(actor.access().id(), clubId, keyword, page, size);
    }

    @Operation(summary = "查询台球用户及七模式已结束活动统计", description = "按姓名包含或完整手机号查询")
    @ApiResponse(responseCode = "200", description = "用户分页和去重活跃人数", useReturnTypeSchema = true)
    @GetMapping("/users")
    @PreAuthorize("hasAuthority('hawkUsers')")
    public Page<User, HawkUserSummary> users(
            @Parameter(hidden = true) @RequestAttribute Actor actor,
            @Parameter(description = "用户姓名") @RequestParam(required = false) String userName,
            @Parameter(description = "完整11位手机号") @RequestParam(required = false) String phone,
            @Parameter(description = "最近活动俱乐部") @RequestParam(required = false) String latestClub,
            @Parameter(description = "最近活动设备名称或SN") @RequestParam(required = false) String device,
            @Parameter(description = "最近活动起始日，含当天") @RequestParam(required = false) LocalDate fromDate,
            @Parameter(description = "最近活动截止日，含当天") @RequestParam(required = false) LocalDate toDate,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        var result = hawk.users(actor.access().id(), keyword,
                new UserFilter(userName, phone, latestClub, device, fromDate, toDate), page, size, false);
        staff.record(actor, "鹰眼设备", "查询用户状态", "返回 " + result.items().size() + " 行", true);
        return result;
    }

    @Operation(summary = "查询已结束活动，按用户或俱乐部及设备二选一")
    @ApiResponse(responseCode = "200", description = "活动明细分页", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "404", description = "用户或设备不可见，或设备已不属于此店")
    @GetMapping("/activities")
    @PreAuthorize("hasAuthority('hawkUsers')")
    public Page<Activity, Void> activities(
            @Parameter(hidden = true) @RequestAttribute Actor actor,
            @RequestParam(required = false) String userId,
            @RequestParam(required = false) String clubId,
            @RequestParam(required = false) String deviceId,
            @RequestParam(required = false) Mode mode,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        // 从设备进入也会显示个人记录，两个页面权限必须同时有效。
        if (deviceId != null) {
            actor.access().scope("hawkClubs");
        }
        var result = hawk.activities(actor.access().id(), userId, clubId, deviceId, mode, page, size);
        staff.record(actor, "鹰眼设备", "查询活动明细", deviceId == null ? "按用户" : "按设备", true);
        return result;
    }

    @Operation(summary = "按当前筛选导出最多 5000 家台球俱乐部")
    @ApiResponse(responseCode = "200", description = "UTF-8 CSV 俱乐部列表",
            content = @Content(mediaType = "text/csv", schema = @Schema(type = "string", format = "binary")))
    @GetMapping(path = "/clubs/export", produces = "text/csv;charset=UTF-8")
    @PreAuthorize("hasAuthority('hawkClubs') and hasAuthority('hawkClubs.export')")
    public void exportClubs(
            @Parameter(hidden = true) @RequestAttribute Actor actor, HttpServletResponse response,
            @Parameter(description = "省或市") @RequestParam(required = false) String region,
            @Parameter(description = "有设备 YES、无设备 NO") @RequestParam(required = false) String hasDevices,
            @Parameter(description = "当前设备名称或SN") @RequestParam(required = false) String device,
            @RequestParam(required = false) String keyword) throws IOException {
        var rows = hawk.clubs(actor.access().id(), keyword,
                new ClubFilter(region, hasDevices, device), 1, 100, true).items();
        var fields = new ExportColumns<Club>(List.of(
                column("俱乐部编号", Club::clubId), column("俱乐部", Club::clubName),
                column("省", Club::province), column("市", Club::city),
                column("当前设备", Club::deviceCount), column("采购", Club::purchaseCount),
                column("租用含续租", Club::rentCount), column("租购未知", Club::unknownOwnershipCount),
                column("上报在线", Club::onlineCount), column("离线", Club::offlineCount),
                column("维修", Club::repairCount), column("打球人数", Club::playerCount),
                column("最近活动", row -> row.lastPlayedAt() == null ? "" : DISPLAY_TIME.format(row.lastPlayedAt()))));
        download(response, "hawk-clubs.csv", CsvExport.encode(fields, rows));
        staff.record(actor, "鹰眼设备", "导出俱乐部", rows.size() + " 行", true);
    }

    @Operation(summary = "按当前筛选导出最多 5000 名台球用户，手机号脱敏")
    @ApiResponse(responseCode = "200", description = "UTF-8 CSV 用户状态",
            content = @Content(mediaType = "text/csv", schema = @Schema(type = "string", format = "binary")))
    @GetMapping(path = "/users/export", produces = "text/csv;charset=UTF-8")
    @PreAuthorize("hasAuthority('hawkUsers') and hasAuthority('hawkUsers.export')")
    public void exportUsers(
            @Parameter(hidden = true) @RequestAttribute Actor actor, HttpServletResponse response,
            @Parameter(description = "用户姓名") @RequestParam(required = false) String userName,
            @Parameter(description = "完整11位手机号") @RequestParam(required = false) String phone,
            @Parameter(description = "最近活动俱乐部") @RequestParam(required = false) String latestClub,
            @Parameter(description = "最近活动设备名称或SN") @RequestParam(required = false) String device,
            @Parameter(description = "最近活动起始日，含当天") @RequestParam(required = false) LocalDate fromDate,
            @Parameter(description = "最近活动截止日，含当天") @RequestParam(required = false) LocalDate toDate,
            @RequestParam(required = false) String keyword) throws IOException {
        var rows = hawk.users(actor.access().id(), keyword,
                new UserFilter(userName, phone, latestClub, device, fromDate, toDate), 1, 100, true).items();
        var fields = new ExportColumns<User>(List.of(
                column("用户编号", User::userId), column("用户", User::userName),
                column("脱敏手机号", User::maskedPhone),
                column("最近活动结束时间", u -> u.latestActivityAt() == null ? "" : DISPLAY_TIME.format(u.latestActivityAt())),
                column("最近活动俱乐部", User::latestClubName),
                column("最近设备", User::latestDeviceName), column("设备SN", User::latestDeviceSn),
                column("已记录打球秒数", User::playedSeconds), column("缺失时长条数", User::missingDurationCount),
                column("AI 参与人次", User::aiCount), column("手动 参与人次", User::manualCount),
                column("挑战 参与人次", User::challengeCount), column("残局 参与人次", User::endgameCount),
                column("守擂 参与人次", User::arenaCount), column("训练 参与人次", User::trainingCount),
                column("评定 参与人次", User::gradingCount)));
        download(response, "hawk-users.csv", CsvExport.encode(fields, rows));
        staff.record(actor, "鹰眼设备", "导出用户状态", rows.size() + " 行", true);
    }

    private void download(HttpServletResponse response, String filename, byte[] bytes) throws IOException {
        response.setContentType("text/csv;charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename=" + filename);
        response.setContentLength(bytes.length);
        var output = response.getOutputStream();
        int chunk = 16 * 1024;
        for (int offset = 0; offset < bytes.length; offset += chunk) {
            output.write(bytes, offset, Math.min(chunk, bytes.length - offset));
        }
    }

    @Operation(summary = "查询设备打球用户", description = "限设备当前所属门店在该店发生的记录")
    @ApiResponse(responseCode = "200", description = "设备打球用户分页", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "404", description = "设备不属于当前店")
    @GetMapping("/players")
    @PreAuthorize("hasAuthority('hawkClubs') and hasAuthority('hawkUsers')")
    public Page<Player, Void> players(
            @Parameter(hidden = true) @RequestAttribute Actor actor,
            @Parameter(description = "当前俱乐部编号") @RequestParam String clubId,
            @Parameter(description = "设备编号") @RequestParam String deviceId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        var result = hawk.players(actor.access().id(), clubId, deviceId, page, size);
        staff.record(actor, "鹰眼设备", "查询设备打球用户", "返回 " + result.items().size() + " 行", true);
        return result;
    }

    @Operation(summary = "查询设备状态变更流水", description = "限设备当前所属门店在该店发生的记录")
    @ApiResponse(responseCode = "200", description = "设备状态变更流水分页", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "404", description = "设备不属于当前店")
    @GetMapping("/status-events")
    @PreAuthorize("hasAuthority('hawkClubs')")
    public Page<StatusEvent, Void> statusEvents(
            @Parameter(hidden = true) @RequestAttribute Actor actor,
            @Parameter(description = "当前俱乐部编号") @RequestParam String clubId,
            @Parameter(description = "设备编号") @RequestParam String deviceId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        var result = hawk.statusEvents(actor.access().id(), clubId, deviceId, page, size);
        staff.record(actor, "鹰眼设备", "查询设备状态变更流水", "返回 " + result.items().size() + " 行", true);
        return result;
    }

    @Operation(summary = "查询设备已履约续租", description = "限设备当前所属门店在该店发生的记录")
    @ApiResponse(responseCode = "200", description = "设备已履约续租分页", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "404", description = "设备不属于当前店")
    @GetMapping("/renewals")
    @PreAuthorize("hasAuthority('hawkClubs')")
    public Page<Renewal, Void> renewals(
            @Parameter(hidden = true) @RequestAttribute Actor actor,
            @Parameter(description = "当前俱乐部编号") @RequestParam String clubId,
            @Parameter(description = "设备编号") @RequestParam String deviceId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        var result = hawk.renewals(actor.access().id(), clubId, deviceId, page, size);
        staff.record(actor, "鹰眼设备", "查询设备已履约续租", "返回 " + result.items().size() + " 行", true);
        return result;
    }
}
