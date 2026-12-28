package com.rigour.mall.identity.internal;

import com.rigour.mall.identity.api.MemberProfiles.Profile;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface MemberProfileMapper {
    Profile find(@Param("id") long id, @Param("lock") boolean lock);

    int update(@Param("id") long id, @Param("p") Profile profile);
}
