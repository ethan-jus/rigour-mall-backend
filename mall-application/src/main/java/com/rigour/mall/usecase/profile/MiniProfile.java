package com.rigour.mall.usecase.profile;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;

public record MiniProfile(
        @Schema(description = "会员展示名。") String displayName,
        @Schema(description = "本人头像临时链接，过期需重新查询。") String avatarUrl,
        @Schema(description = "微信已核验手机号，仅本人可见。") String verifiedPhone,
        @Schema(description = "个人简介。") String bio,
        @Schema(description = "性别，未设置为空。", allowableValues = {"MALE", "FEMALE"}) String gender,
        @Schema(description = "出生日期。") LocalDate birthday,
        @Schema(description = "个人所在地省份。") String province,
        @Schema(description = "个人所在地城市。") String city,
        @Schema(description = "个人所在地区县。") String district,
        @Schema(description = "仍可采购的默认归属俱乐部 ID。") String primaryClubId,
        @Schema(description = "默认归属俱乐部名称。") String primaryClubName) {}
