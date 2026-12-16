package com.rigour.mall.operations.api;

import com.rigour.mall.foundation.BizException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.regex.Pattern;

/** 首页运营配置。时间均为 UTC，跨域目标及图片资格由应用层提供。 */
public interface Banners {
    enum Status { PENDING, ENABLED, DISABLED }
    enum Phase { PENDING, DISABLED, SCHEDULED, ACTIVE, ENDED, INVALID }
    enum Direction { UP, DOWN }

    record Draft(String title, String subtitle, String content, String targetType, String categoryCode,
                 String saleProductNo, LocalDateTime startAt, LocalDateTime endAt) {
        private static final Pattern UNSAFE = Pattern.compile("(?i)<[/!a-z?][^>]*>|\\[[^\\]]*]\\s*\\(");

        /** 新内容必须能安全按行渲染。返回第一个无效字段名，完整时返回 null。 */
        public String invalidField() {
            if (blank(content) || length(content) > 20000 || UNSAFE.matcher(content).find()) {
                return "content";
            }
            return invalidMetadata();
        }

        private String invalidMetadata() {
            if (blank(title) || length(title) > 100) {
                return "title";
            }
            if (subtitle != null && length(subtitle) > 300) {
                return "subtitle";
            }
            if (startAt == null || startAt.getYear() < 1000 || startAt.getYear() > 9999) {
                return "startAt";
            }
            if (endAt == null || !startAt.isBefore(endAt) || endAt.getYear() > 9999) {
                return "endAt";
            }
            boolean listing = "LISTING".equals(targetType);
            boolean category = "CATEGORY".equals(targetType);
            if (!listing && !category && !"ALL_CATEGORIES".equals(targetType)) {
                return "targetType";
            }
            if (listing || category ? blank(categoryCode) || length(categoryCode) > 64 : categoryCode != null) {
                return "categoryCode";
            }
            if (listing ? blank(saleProductNo) || length(saleProductNo) > 40 : saleProductNo != null) {
                return "saleProductNo";
            }
            return null;
        }

        private static int length(String value) {
            return value.codePointCount(0, value.length());
        }

        private static boolean blank(String value) {
            return value == null || value.isBlank();
        }
    }

    record Image(long fileId, String key) {}
    record Banner(long id, String title, String subtitle, String content, String targetType, String categoryCode,
                  String saleProductNo, LocalDateTime startAt, LocalDateTime endAt, Long imageFileId,
                  String imageKey, boolean legacyTarget, boolean enabled, LocalDateTime firstEnabledAt,
                  int sortOrder, long version, LocalDateTime updatedAt, Long updatedBy, boolean hasContent) {
        /** 列表与首页不加载大段正文，保存、上架及详情读取均校验全文。 */
        public boolean complete() {
            return !legacyTarget && hasContent
                    && (content == null ? draft().invalidMetadata() == null : draft().invalidField() == null);
        }

        public Draft draft() {
            return new Draft(title, subtitle, content, targetType, categoryCode, saleProductNo, startAt, endAt);
        }

        public Status status() {
            return enabled ? Status.ENABLED : firstEnabledAt == null ? Status.PENDING : Status.DISABLED;
        }

        /** 排期只影响可见性，不改写人工上架标志。 */
        public Phase phase(LocalDateTime now, boolean valid) {
            if (!enabled) {
                return firstEnabledAt == null ? Phase.PENDING : Phase.DISABLED;
            }
            if (!valid) {
                return Phase.INVALID;
            }
            if (now.isBefore(startAt)) {
                return Phase.SCHEDULED;
            }
            return now.isBefore(endAt) ? Phase.ACTIVE : Phase.ENDED;
        }

        public void requireEditable(long expected) {
            checkVersion(expected);
            if (enabled) {
                throw BizException.stateConflict("已上架的 Banner 须先下架");
            }
        }

        public void checkVersion(long expected) {
            if (expected != version) {
                throw BizException.versionConflict("Banner 已更新，请刷新后重试");
            }
        }
    }

    record Setting(int intervalSeconds, long version) {}
    record Counts(long total, long enabled, long pending, long disabled) {}

    /** 未删除的配置，找不到时返回业务 404。 */
    Banner get(long id);

    /** 按全局顺序取一段未删除配置，调用方可多取相邻两行。 */
    List<Banner> list(long offset, int limit);

    /** 统计全部未删除配置，不含动态展示数。 */
    Counts counts();

    /** 取尚未结束的上架候选，含未来排期，最终展示仍须核对目标和图片。 */
    List<Banner> candidates(LocalDateTime now);

    /** 缺失或旧值无效时展示间隔回落到 5 秒。 */
    Setting setting();

    /** 只更新间隔，版本已变返回冲突。 */
    void interval(long staffId, long version, int seconds);

    /** 已成功新增的请求禁止重复使用，包括已经逻辑删除的记录。 */
    void checkCreate(long staffId, String key);

    /** 追加待上架记录，同一员工及请求键重复时拒绝。 */
    void create(long staffId, long id, String key, Draft draft, Image image);

    /** 完整替换未上架配置，状态不允许或版本不符时拒绝。 */
    void edit(long staffId, long id, long version, Draft draft, Image image);

    /** 上架前调用方须复核完整性，状态未变化或旧版本返回冲突。 */
    void visibility(long staffId, Banner banner, boolean enabled);

    /** 串行复核全局相邻关系，任一版本失效均拒绝交换。 */
    Banner move(long staffId, long id, long version, Direction direction, long neighborId, long neighborVersion);

    /** 逻辑删除并返回旧配置供图片清理，已上架或版本不符返回冲突。 */
    Banner delete(long staffId, long id, long version);

    /** 文件清理前核对所有存活引用。 */
    boolean referenced(long bannerId, long fileId, String key);
}
