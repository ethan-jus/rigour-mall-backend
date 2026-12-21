package com.rigour.mall.operations.api;

import com.rigour.mall.foundation.BizException;
import java.time.LocalDateTime;
import java.util.List;

/** 首页公告。时间均为 UTC；状态与展示阶段分离，排期不改写发布状态。 */
public interface Announcements {
    enum Status { PENDING, PUBLISHED, OFFLINE }
    enum Phase { PENDING, SCHEDULED, ACTIVE, ENDED, OFFLINE }

    record Draft(String title, String content, LocalDateTime startAt, LocalDateTime endAt) {
        /** 返回第一个无效字段名，完整时返回 null。 */
        public String invalidField() {
            if (!HomeContent.validTitle(title)) {
                return "title";
            }
            if (!HomeContent.validContent(content)) {
                return "content";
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

    record Notice(long id, String title, String content, LocalDateTime startAt, LocalDateTime endAt,
                  boolean enabled, Status status, LocalDateTime firstPublishedAt, long version,
                  LocalDateTime updatedAt, Long updatedBy) {
        /** 排期只影响可见性，不改写人工发布标志。历史行缺少截止时间时视为已结束，不展示也不猜测时间。 */
        public Phase phase(LocalDateTime now) {
            if (status == Status.PENDING) {
                return Phase.PENDING;
            }
            if (status == Status.OFFLINE) {
                return Phase.OFFLINE;
            }
            if (startAt == null || endAt == null) {
                return Phase.ENDED;
            }
            if (now.isBefore(startAt)) {
                return Phase.SCHEDULED;
            }
            return now.isBefore(endAt) ? Phase.ACTIVE : Phase.ENDED;
        }

        public boolean active(LocalDateTime now) {
            return status == Status.PUBLISHED && phase(now) == Phase.ACTIVE;
        }

        public void checkVersion(long expected) {
            if (expected != version) {
                throw BizException.versionConflict("公告已更新，请刷新后重试");
            }
        }

        public void requireDeletable(long expected) {
            checkVersion(expected);
            if (status == Status.PUBLISHED) {
                throw BizException.stateConflict("已发布的公告须先下线再删除");
            }
        }
    }

    record Counts(long total, long published, long visible, long pending, long offline) {}

    /** 未删除的公告，找不到时返回业务 404。 */
    Notice get(long id);

    /** 按创建时间倒序取一段未删除公告。 */
    List<Notice> list(long offset, int limit);

    /** 统计全部未删除公告；展示数由调用方传入当前时间计算。 */
    Counts counts(LocalDateTime now);

    /** 取尚未结束的已发布候选，含未来排期，最终展示仍按当前时间判断。 */
    List<Notice> candidates(LocalDateTime now);

    /** 已成功新增的请求禁止重复使用，包括已经逻辑删除的记录。 */
    void checkCreate(long staffId, String key);

    /** 新增草稿，同一员工及请求键重复时拒绝。 */
    void create(long staffId, long id, String key, Draft draft);

    /** 完整替换内容；任何状态编辑后都回到草稿，版本不符时拒绝。 */
    void edit(long staffId, long id, long version, Draft draft);

    /** 发布或下线，状态未变化或旧版本返回冲突。 */
    void visibility(long staffId, Notice notice, boolean enabled);

    /** 逻辑删除草稿或已下线公告并返回旧记录，已发布或版本不符返回冲突。 */
    Notice delete(long staffId, long id, long version);
}
