package com.rigour.mall.operations.api;

import com.rigour.mall.foundation.BizException;
import java.time.LocalDateTime;
import java.util.List;

/** 首页热销推荐商品。模式、单品阈值与手动两列配置；时间均为 UTC。 */
public interface HomeHot {
    enum Mode { AUTO, MANUAL }
    enum Status { PENDING, ENABLED, DISABLED }
    enum Phase { PENDING, DISABLED, SCHEDULED, ACTIVE, ENDED, INVALID }

    record Draft(String saleProductNo, Integer rowNo, Integer position, LocalDateTime startAt, LocalDateTime endAt) {
        /** 返回第一个无效字段名，完整时返回 null。 */
        public String invalidField() {
            if (HomeContent.blank(saleProductNo) || HomeContent.length(saleProductNo) > 40) {
                return "saleProductNo";
            }
            if (rowNo == null || rowNo < 1 || rowNo > 9999) {
                return "rowNo";
            }
            if (position == null || (position != 1 && position != 2)) {
                return "position";
            }
            if (startAt == null || startAt.getYear() < 1000 || startAt.getYear() > 9999) {
                return "startAt";
            }
            if (endAt == null || !startAt.isBefore(endAt) || endAt.getYear() > 9999) {
                return "endAt";
            }
            return null;
        }
    }

    record Manual(long id, String saleProductNo, Integer rowNo, Integer position, LocalDateTime startAt,
                  LocalDateTime endAt, boolean enabled, LocalDateTime firstEnabledAt, long version,
                  LocalDateTime updatedAt, Long updatedBy) {
        public Status status() {
            return enabled ? Status.ENABLED : firstEnabledAt == null ? Status.PENDING : Status.DISABLED;
        }

        /** 排期只影响可见性，不改写人工生效标志；商品不可用或历史行缺少排期时阶段为 INVALID。 */
        public Phase phase(LocalDateTime now, boolean valid) {
            if (!enabled) {
                return firstEnabledAt == null ? Phase.PENDING : Phase.DISABLED;
            }
            if (!valid || rowNo == null || position == null || startAt == null || endAt == null) {
                return Phase.INVALID;
            }
            if (now.isBefore(startAt)) {
                return Phase.SCHEDULED;
            }
            return now.isBefore(endAt) ? Phase.ACTIVE : Phase.ENDED;
        }

        public Draft draft() {
            return new Draft(saleProductNo, rowNo, position, startAt, endAt);
        }

        public void checkVersion(long expected) {
            if (expected != version) {
                throw BizException.versionConflict("热销配置已更新，请刷新后重试");
            }
        }

        public void requireEditable(long expected) {
            checkVersion(expected);
            if (enabled) {
                throw BizException.stateConflict("已生效的热销配置须先下线");
            }
        }
    }

    record Threshold(long id, String saleProductNo, int threshold, long version, LocalDateTime updatedAt) {}

    record Setting(Mode mode, int defaultThreshold, long version) {}

    record Counts(long total, long enabled, long pending, long disabled) {}

    /** 当前首页热销设置，缺少单例设置行时返回业务冲突。 */
    Setting setting();

    /** 切换推荐模式；保留两套已保存配置，只改当前生效模式。 */
    void mode(long staffId, long version, Mode mode);

    /** 锁定首页设置行，串行化模式切换和手动热销生效冲突校验。 */
    void lockSettings();

    /** 已配置阈值的商品，未配置的商品使用全局默认阈值。 */
    List<Threshold> thresholds();

    /** 保存单商品阈值；新建时 expectedVersion 为空或 0，更新时须匹配当前版本。 */
    Threshold saveThreshold(long staffId, long newId, String saleProductNo, Long expectedVersion, int threshold);

    Manual getManual(long id);

    /** 按排号、位置、主键取一段未删除的手动热销配置。 */
    List<Manual> manuals(long offset, int limit);

    Counts manualCounts();

    /** 已生效且尚未结束的手动配置，含未来排期。 */
    List<Manual> manualCandidates(LocalDateTime now);

    /** 与给定排期重叠的其他已生效手动配置，须在锁定设置行后调用。 */
    List<Manual> overlappingManual(long excludeId, LocalDateTime startAt, LocalDateTime endAt);

    /** 已成功新增的请求禁止重复使用，包括已经逻辑删除的记录。 */
    void checkCreate(long staffId, String key);

    void create(long staffId, long id, String key, Draft draft);

    /** 完整替换未生效配置，状态不允许或版本不符时拒绝。 */
    void edit(long staffId, long id, long version, Draft draft);

    /** 生效或下线，状态未变化或旧版本返回冲突。 */
    void visibility(long staffId, Manual manual, boolean enabled);

    /** 逻辑删除未生效配置并返回旧记录。 */
    Manual delete(long staffId, long id, long version);
}
