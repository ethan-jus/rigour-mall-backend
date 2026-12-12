package com.rigour.mall.identity.internal;

import com.rigour.mall.identity.api.StaffPlatform.*;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
interface NavigationMapper {
    List<Capability> capabilities();

    List<Menu> menus();

    void insert(Menu row);

    int edit(Menu row);

    int delete(@Param("id") long id, @Param("version") long version);

    List<Grant> effectiveGrants(@Param("accountId") long accountId);
}
