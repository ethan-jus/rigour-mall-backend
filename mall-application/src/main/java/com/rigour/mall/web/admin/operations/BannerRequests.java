package com.rigour.mall.web.admin.operations;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.rigour.mall.operations.api.Banners.Direction;
import com.rigour.mall.operations.api.Banners.Draft;
import com.rigour.mall.usecase.operations.BannerFieldError;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;

final class BannerRequests {
    private BannerRequests() {}

    interface Strict {
        // 局部拒绝未知属性，尤其禁止自行指定 URL、文件引用、排位或发布状态。
        @JsonAnySetter
        default void unexpected(String name, Object value) {
            throw new IllegalArgumentException("请求中包含未允许的字段");
        }
    }

    @Schema(name = "BannerConfigRequest")
    record Config(@NotBlank @Schema(maxLength = 100) String title, @Schema(maxLength = 300) String subtitle,
                  @NotBlank @Schema(maxLength = 20000) String content,
                  @NotBlank @Schema(allowableValues = {"ALL_CATEGORIES", "CATEGORY", "LISTING"}) String targetType,
                  String categoryCode, String saleProductNo,
                  @NotBlank @Schema(format = "date-time", example = "2026-12-20T00:00:00+08:00") String startAt,
                  @NotBlank @Schema(format = "date-time", example = "2027-01-01T00:00:00+08:00") String endAt,
                  @Positive @Schema(description = "编辑必传，新增省略") Long version) implements Strict {
        Draft draft(boolean edit) {
            if (edit != (version != null)) {
                throw new BannerFieldError("version", "仅编辑时必须提交当前版本");
            }
            String sub = subtitle == null || subtitle.isBlank() ? null : subtitle.strip();
            return new Draft(title.strip(), sub, content.replace("\r\n", "\n").replace('\r', '\n').strip(),
                    targetType, categoryCode, saleProductNo, utc(startAt, "startAt"), utc(endAt, "endAt"));
        }

        private static LocalDateTime utc(String value, String field) {
            if (value.matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(Z|[+-]\\d{2}:\\d{2})")) {
                try {
                    return OffsetDateTime.parse(value).withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
                } catch (DateTimeParseException ex) {
                    throw new BannerFieldError(field, "日期或时区偏移无效");
                }
            }
            throw new BannerFieldError(field, "请使用精确到秒且带时区的 RFC 3339 时间");
        }
    }

    @Schema(name = "BannerVisibilityRequest")
    record Visibility(@NotNull @Positive Long version, @NotNull Boolean enabled) implements Strict {}

    @Schema(name = "BannerPositionRequest")
    record Position(@NotNull @Positive Long version, @NotNull Direction direction,
                    @NotBlank @Pattern(regexp = "[1-9][0-9]{0,18}") String neighborId,
                    @NotNull @Positive Long neighborVersion) implements Strict {}

    @Schema(name = "BannerIntervalRequest")
    record Interval(@NotNull @Positive Long version,
                    @NotNull @Schema(description = "轮播秒数，只允许 3 或 5") Integer intervalSeconds) implements Strict {}
}
