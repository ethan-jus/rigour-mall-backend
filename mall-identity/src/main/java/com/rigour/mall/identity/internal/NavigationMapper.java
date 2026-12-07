package com.rigour.mall.identity.internal;

import com.rigour.mall.identity.api.StaffPlatform.*;

import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
interface NavigationMapper {
    @Select(
            "SELECT code,name,page_code,view_key,sort_order,scope_kind FROM iam_permission ORDER BY"
                + " sort_order,code")
    List<Capability> capabilities();

    @Select(
            "SELECT"
                + " id,parent_id,title,icon,permission_code,route_path,sort_order,enabled,source_type,version"
                + " FROM iam_menu ORDER BY sort_order,id")
    List<Menu> menus();

    @Insert(
            """
INSERT INTO iam_menu(id,parent_id,title,icon,permission_code,route_path,sort_order,enabled,source_type)
VALUES(#{id},#{parentId},#{title},#{icon},#{permissionCode},#{routePath},#{sortOrder},#{enabled},#{sourceType})
""")
    void insert(Menu row);

    @Update(
            """
UPDATE iam_menu SET parent_id=#{parentId},title=#{title},icon=#{icon},permission_code=#{permissionCode},
    route_path=#{routePath},sort_order=#{sortOrder},enabled=#{enabled},source_type=#{sourceType},version=version+1
WHERE id=#{id} AND version=#{version}
""")
    int edit(Menu row);

    @Delete("DELETE FROM iam_menu WHERE id=#{id} AND version=#{version}")
    int delete(String id, long version);

    @Select(
            """
SELECT g.permission_code AS code,g.data_scope AS scope FROM iam_role_grant g
JOIN iam_role r ON r.code=g.role_code AND r.enabled
JOIN iam_account_role ar ON ar.role_code=g.role_code
LEFT JOIN iam_permission p ON p.code=g.permission_code
LEFT JOIN iam_role_grant pg ON pg.role_code=g.role_code AND pg.permission_code=p.page_code
WHERE ar.account_id=#{id} AND (p.page_code IS NULL OR pg.permission_code IS NOT NULL)
""")
    List<Grant> effectiveGrants(String id);
}
