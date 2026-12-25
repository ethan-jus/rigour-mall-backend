package com.rigour.mall.identity.internal;

import java.time.LocalDateTime;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface MemberAuthMapper {
    record BindingRow(long id, long userId, String bindStatus) {}

    record MemberRow(long id, String userNo, String displayName, String verifiedPhone, LocalDateTime phoneVerifiedAt,
                     String status, long version) {}

    BindingRow lockBinding(@Param("appId") String appId, @Param("openId") String openId);

    Long findBindingUserId(@Param("appId") String appId, @Param("openId") String openId);

    MemberRow lockUser(@Param("id") long id);

    Long findUserIdByPhone(@Param("phone") String phone);

    int countOtherBindingsForUser(@Param("userId") long userId, @Param("excludeId") long excludeId,
                                  @Param("appId") String appId);

    int insertUser(@Param("id") long id, @Param("userNo") String userNo);

    int insertBinding(@Param("id") long id, @Param("userId") long userId, @Param("appId") String appId,
                      @Param("openId") String openId, @Param("unionId") String unionId);

    int reactivateBinding(@Param("id") long id, @Param("unionId") String unionId);

    int moveBinding(@Param("id") long id, @Param("userId") long userId);

    int verifyPhone(@Param("id") long id, @Param("phone") String phone);

    int bumpVersion(@Param("id") long id);

    int touchLogin(@Param("id") long id);

    int updateDisplayNameIfReplaceable(@Param("id") long id, @Param("displayName") String displayName,
                                       @Param("replaceableName") String replaceableName);
}
