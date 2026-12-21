package com.rigour.mall.web.admin.operations;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.rigour.mall.operations.api.Announcements.Draft;
import com.rigour.mall.usecase.operations.HomeFieldError;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;

final class AnnouncementRequests {
    private AnnouncementRequests() {}

    interface Strict {
        // 局部拒绝未知属性，尤其禁止自行指定发布状态、版本或审计字段。
        @JsonAnySetter
        default void unexpected(String name, Object value) {
            throw new IllegalArgumentException("请求中包含未允许的字段");
        }
    }

    @Schema(name = "AnnouncementConfigRequest")
    record Config(@NotBlank @Schema(maxLength = 100) String title,
                  @NotBlank @Schema(maxLength = 20000) String content,
                  @NotBlank @Schema(format = "date-time", example = "2026-12-20T00:00:00+08:00") String startAt,
                  @NotBlank @Schema(format = "date-time", example = "2027-01-01T00:00:00+08:00") String endAt,
                  @Positive @Schema(description = "编辑必传，新增省略") Long version) implements Strict {
        Draft draft(boolean edit) {
            if (edit != (version != null)) {
                throw new HomeFieldError("version", "仅编辑时必须提交当前版本");
            }
            return new Draft(title.strip(), content.replace("\r\n", "\n").replace('\r', '\n').strip(),
                    utc(startAt, "startAt"), utc(endAt, "endAt"));
        }

        private static LocalDateTime utc(String value, String field) {
            if (value.matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(Z|[+-]\\d{2}:\\d{2})")) {
                try {
                    return OffsetDateTime.parse(value).withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
                } catch (DateTimeParseException ex) {
                    throw new HomeFieldError(field, "日期或时区偏移无效");
                }
            }
            throw new HomeFieldError(field, "请使用精确到秒且带时区的 RFC 3339 时间");
        }
    }

    @Schema(name = "AnnouncementVisibilityRequest")
    record Visibility(@NotNull @Positive Long version, @NotNull Boolean enabled) implements Strict {}
}
