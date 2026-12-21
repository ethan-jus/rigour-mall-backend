package com.rigour.mall.web.admin.operations;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.rigour.mall.operations.api.HomeHot.Draft;
import com.rigour.mall.operations.api.HomeHot.Mode;
import com.rigour.mall.usecase.operations.HomeFieldError;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;

final class HomeHotRequests {
    private HomeHotRequests() {}

    interface Strict {
        // 局部拒绝未知属性，尤其禁止自行指定生效状态、版本或审计字段。
        @JsonAnySetter
        default void unexpected(String name, Object value) {
            throw new IllegalArgumentException("请求中包含未允许的字段");
        }
    }

    @Schema(name = "HomeHotModeRequest")
    record ModeRequest(@NotNull @Positive Long version, @NotNull Mode mode) implements Strict {}

    @Schema(name = "HomeHotThresholdRequest")
    record ThresholdRequest(@NotNull @Min(0) @Max(1_000_000_000) Integer threshold,
                            @Min(0) @Schema(description = "已有阈值行必传当前版本，新配置可省略或为 0") Long version)
            implements Strict {}

    @Schema(name = "HomeHotManualRequest")
    record ManualConfig(@NotBlank @Size(max = 40) String saleProductNo,
                        @NotNull @Min(1) @Max(9999) Integer rowNo,
                        @NotNull @Min(1) @Max(2) Integer position,
                        @NotBlank @Schema(format = "date-time", example = "2026-12-20T00:00:00+08:00") String startAt,
                        @NotBlank @Schema(format = "date-time", example = "2027-01-01T00:00:00+08:00") String endAt,
                        @Positive @Schema(description = "编辑必传，新增省略") Long version) implements Strict {
        Draft draft(boolean edit) {
            if (edit != (version != null)) {
                throw new HomeFieldError("version", "仅编辑时必须提交当前版本");
            }
            return new Draft(saleProductNo.strip(), rowNo, position, utc(startAt, "startAt"), utc(endAt, "endAt"));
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

    @Schema(name = "HomeHotVisibilityRequest")
    record Visibility(@NotNull @Positive Long version, @NotNull Boolean enabled) implements Strict {}
}
