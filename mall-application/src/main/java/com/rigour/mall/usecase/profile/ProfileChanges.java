package com.rigour.mall.usecase.profile;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.MemberProfiles.Profile;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;

@Schema(description = "只提交有变化的资料。省略或 null 保持原值，除名字外空字符串清除。")
public record ProfileChanges(
        @Schema(description = "展示名，去除首尾空白后 2～24 个字符，不含 @、尖括号、斜杠及控制字符。", example = "小林")
        String displayName,
        @Schema(description = "个人简介，最多 200 字。", example = "喜欢台球") @Size(max = 200) String bio,
        @Schema(description = "性别，男 MALE、女 FEMALE，空字符串清除。", example = "MALE")
        @Pattern(regexp = "MALE|FEMALE|") String gender,
        @Schema(description = "出生日期 yyyy-MM-dd，不晚于今天，空字符串清除。", example = "2000-01-01")
        @Pattern(regexp = "[1-9]\\d{3}-\\d{2}-\\d{2}|") String birthday,
        @Schema(description = "个人所在地省份。", example = "浙江省") @Size(max = 64) String province,
        @Schema(description = "个人所在地城市。", example = "杭州市") @Size(max = 64) String city,
        @Schema(description = "个人所在地区县。", example = "西湖区") @Size(max = 64) String district,
        @Schema(description = "可采购俱乐部 ID，十进制字符串，空字符串取消默认归属。", example = "12001")
        @Pattern(regexp = "[1-9]\\d{0,18}|") String primaryClubId) {

    Profile apply(Profile current, LocalDate today) {
        return new Profile(current.id(), name(current.displayName()), current.verifiedPhone(), current.phoneVerifiedAt(),
                text(bio, current.bio()), text(gender, current.gender()), date(current.birthday(), today),
                text(province, current.province()), text(city, current.city()), text(district, current.district()),
                clubId(current.primaryClubId()), current.avatarKey());
    }

    private String name(String previous) {
        if (displayName == null) {
            return previous;
        }
        String value = displayName.strip();
        int length = value.codePointCount(0, value.length());
        if (length < 2 || length > 24 || displayName.codePoints().anyMatch(Character::isISOControl)
                || value.codePoints().anyMatch(c -> "@<>/\\".indexOf(c) >= 0)) {
            throw BizException.badRequest("displayName", "名字应为 2～24 个字符，不能包含 @、尖括号、斜杠或控制字符");
        }
        return value;
    }

    private LocalDate date(LocalDate previous, LocalDate today) {
        if (birthday == null || birthday.isEmpty()) {
            return birthday == null ? previous : null;
        }
        try {
            LocalDate date = LocalDate.parse(birthday);
            if (date.isAfter(today)) {
                throw BizException.badRequest("birthday", "生日不能晚于今天");
            }
            return date;
        } catch (DateTimeParseException invalid) {
            throw BizException.badRequest("birthday", "请填写有效的出生日期");
        }
    }

    private Long clubId(Long previous) {
        if (primaryClubId == null || primaryClubId.isEmpty()) {
            return primaryClubId == null ? previous : null;
        }
        try {
            return Long.valueOf(primaryClubId);
        } catch (NumberFormatException invalid) {
            throw BizException.badRequest("primaryClubId", "俱乐部编号无效");
        }
    }

    private static String text(String input, String previous) {
        if (input == null) {
            return previous;
        }
        return input.isBlank() ? null : input.strip();
    }
}
