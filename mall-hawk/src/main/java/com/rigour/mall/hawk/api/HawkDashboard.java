package com.rigour.mall.hawk.api;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 台球系统只读查询。actorId 为已鉴权的商城员工，其他 ID 均为台球系统原始标识。
 * 分页从 1 开始，导出一次取全且不超过 5000 行。参数错误、资料失效和上游不可用均抛业务异常。
 */
public interface HawkDashboard {
    enum Mode {
        AI, MANUAL, CHALLENGE, ENDGAME, ARENA, TRAINING, GRADING
    }

    record Page<T, S>(List<T> items, long total, int page, int size, S summary) {}

    record ClubFilter(String region, String hasDevices, String device) {}

    record UserFilter(String userName, String phone, String latestClub, String device,
                      LocalDate fromDate, LocalDate toDate) {}

    record Renewal(String clubId, String deviceId, LocalDate startDate, LocalDate endDate) {}

    record StatusEvent(String clubId, String deviceId, Integer previousStatus, Integer newStatus,
                       String source, OffsetDateTime changedAt) {}

    record Player(String clubId, String deviceId, String userId, String userName, String maskedPhone,
                  Long activityCount, Long playedSeconds, Long missingDurationCount, OffsetDateTime lastPlayedAt) {}

    record HawkClubSummary(long clubCount, long deviceCount, long purchaseCount, long rentCount,
                       long onlineCount, long unknownOwnershipCount, Long offlineCount, Long repairCount) {}

    record Club(String clubId, String clubName, String province, String city, long deviceCount,
                long purchaseCount, long rentCount, long onlineCount, long unknownOwnershipCount,
                Long offlineCount, Long repairCount, Long playerCount, OffsetDateTime lastPlayedAt) {}

    /** 设备状态和累计秒数均取上报值，不推算物理开关机或营业时长。 */
    record Device(String clubId, String deviceId, String sn, String deviceName, String site,
                  Integer status, OffsetDateTime lastOnlineTime, Long onlineSeconds, Integer cooperationType,
                  LocalDate startDate, LocalDate endDate, boolean contractNeedsReview,
                  Long playerCount, OffsetDateTime lastPlayedAt, Long aiCount, Long manualCount,
                  Long challengeCount, Long endgameCount, Long arenaCount, Long trainingCount, Long gradingCount) {}

    record HawkUserSummary(long userCount, long todayUsers, long yesterdayUsers, long last30Users) {}

    record User(String userId, String userName, String maskedPhone, OffsetDateTime latestActivityAt,
                String latestClubName, String latestDeviceName, String latestDeviceSn,
                long aiCount, long manualCount, long challengeCount,
                long endgameCount, long arenaCount, long trainingCount, long gradingCount,
                Long playedSeconds, Long missingDurationCount) {}

    /** 已结束活动；模式明细字段仅在该模式有来源时返回，其余为空。 */
    record Activity(String recordId, Mode mode, String userId, String userName, String clubId,
                    String clubName, String deviceId, String deviceName, String deviceSn,
                    OffsetDateTime startedAt, OffsetDateTime endedAt, Long durationSeconds, String result,
                    String ballType, Integer gameScore, Boolean gameWin, Integer totalFrames,
                    Integer totalFouls, Integer totalShot, Integer potSuccessRate, String questionName,
                    Integer challengeGrade, Integer challengeStage, String questionId, Integer shotCount,
                    String totalScore, String maxScore, Integer examLevel, Integer questionCount) {}

    /** 按店名取全量范围内的俱乐部及筛选汇总。导出另需按钮权限，超限拒绝。 */
    Page<Club, HawkClubSummary> clubs(long actorId, String keyword, ClubFilter filter,
            int page, int size, boolean export);

    /** 按俱乐部和设备关键字取当前设备，俱乐部失效返回未找到。 */
    Page<Device, Void> devices(long actorId, String clubId, String keyword, int page, int size);

    /** 需个人记录权限，按姓名或电话查询用户和去重统计。导出另需按钮权限，超限拒绝。 */
    Page<User, HawkUserSummary> users(long actorId, String keyword, UserFilter filter,
            int page, int size, boolean export);

    /** 需个人记录权限，按用户或俱乐部与设备组合取已结束活动，关联不匹配拒绝。 */
    Page<Activity, Void> activities(long actorId, String userId, String clubId, String deviceId,
                                    Mode mode, int page, int size);

    /** 设备打球用户，仅限当前店。 */
    Page<Player, Void> players(long actorId, String clubId, String deviceId, int page, int size);

    /** 设备状态变更流水，仅限当前店。 */
    Page<StatusEvent, Void> statusEvents(long actorId, String clubId, String deviceId, int page, int size);

    /** 只展示当前门店可验证的续租合同。 */
    Page<Renewal, Void> renewals(long actorId, String clubId, String deviceId, int page, int size);
}
