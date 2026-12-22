package com.rigour.mall.identity.internal;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface MemberAuthMapper {
    record BindingRow(long id, long userId, String bindStatus) {}

    record MemberRow(long id, String userNo, String displayName, String verifiedPhone, String status, long version) {}

    BindingRow lockBinding(@Param("appId") String appId, @Param("openId") String openId);

    MemberRow lockUser(@Param("id") long id);

    int insertUser(@Param("id") long id, @Param("userNo") String userNo);

    int insertBinding(@Param("id") long id, @Param("userId") long userId, @Param("appId") String appId,
                      @Param("openId") String openId, @Param("unionId") String unionId);

    int reactivateBinding(@Param("id") long id, @Param("unionId") String unionId);

    int touchLogin(@Param("id") long id);
}
