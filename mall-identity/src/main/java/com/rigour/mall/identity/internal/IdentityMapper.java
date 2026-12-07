package com.rigour.mall.identity.internal;

import com.rigour.mall.identity.api.StaffPlatform.*;

import org.apache.ibatis.annotations.*;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
interface IdentityMapper {
    record AccountRow(
            String id,
            String username,
            String name,
            String phone,
            boolean enabled,
            long version,
            LocalDateTime lastLogin,
            LocalDateTime createdAt) {}

    record MemberRole(String accountId, String code, String name) {}

    record MemberUnit(String accountId, String id, String name, String kind) {}

    record RoleRow(String code, String name, boolean builtin, boolean enabled, long version) {}

    record RoleGrant(String roleCode, String code, Scope scope) {}

    @Select(
            "SELECT"
                + " id,username,password_hash,credential_version,enabled,COALESCE(locked_until>CURRENT_TIMESTAMP,0)"
                + " AS locked FROM iam_account WHERE username=#{username} AND NOT deleted")
    Credentials credentials(String username);

    @Select(
            "SELECT id,username,display_name AS name,phone,enabled,version,last_login,created_at"
                + " FROM iam_account WHERE id=#{id} AND NOT deleted")
    AccountRow account(String id);

    @Select("SELECT code FROM iam_role WHERE code='SUPER_ADMIN' FOR UPDATE")
    String lockAdministration();

    @Select("SELECT COUNT(*) FROM iam_account")
    int countAllAccounts();

    @Insert(
            "INSERT INTO iam_account(id,username,display_name,phone,password_hash,enabled)"
                + " VALUES(#{id},#{username},#{name},#{phone},#{hash},TRUE)")
    void insertAccount(String id, String username, String name, String phone, String hash);

    @Update(
            "UPDATE iam_account SET display_name=#{name},phone=#{phone},version=version+1 WHERE"
                + " id=#{id} AND version=#{version} AND NOT deleted")
    int editAccount(String id, long version, String name, String phone);

    @Update(
            "UPDATE iam_account SET"
                + " enabled=#{enabled},credential_version=credential_version+1,version=version+1"
                + " WHERE id=#{id} AND version=#{version} AND NOT deleted")
    int status(String id, long version, boolean enabled);

    @Update(
            "UPDATE iam_account SET"
                + " deleted=TRUE,enabled=FALSE,credential_version=credential_version+1,version=version+1"
                + " WHERE id=#{id} AND version=#{version} AND NOT deleted")
    int deleteAccount(String id, long version);

    @Update(
            "UPDATE iam_account SET"
                + " password_hash=#{hash},credential_version=credential_version+1,failed_attempts=0,locked_until=NULL,version=version+1"
                + " WHERE id=#{id} AND version=#{version} AND NOT deleted")
    int password(String id, long version, String hash);

    @Update(
            "UPDATE iam_account SET"
                + " failed_attempts=0,locked_until=NULL,last_login=CURRENT_TIMESTAMP WHERE"
                + " username=#{username} AND enabled AND NOT deleted")
    void loginSuccess(String username);

    @Update(
            """
UPDATE iam_account SET failed_attempts=IF(locked_until IS NOT NULL,1,failed_attempts+1),
    locked_until=IF(failed_attempts>=5,DATE_ADD(CURRENT_TIMESTAMP,INTERVAL 30 MINUTE),NULL)
WHERE username=#{username} AND enabled AND NOT deleted AND (locked_until IS NULL OR locked_until<=CURRENT_TIMESTAMP)
""")
    void loginFailure(String username);

    @Insert("INSERT INTO iam_account_role(account_id,role_code) VALUES(#{id},#{code})")
    void bindRole(String id, String code);

    @Insert("INSERT INTO iam_account_unit(account_id,unit_id) VALUES(#{id},#{unit})")
    void bindUnit(String id, String unit);

    @Delete("DELETE FROM iam_account_role WHERE account_id=#{id}")
    void clearRoles(String id);

    @Delete("DELETE FROM iam_account_unit WHERE account_id=#{id}")
    void clearUnits(String id);

    String IDS =
            "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach>";

    @Select(
            "<script>SELECT ar.account_id,r.code,r.name FROM iam_account_role ar JOIN iam_role r ON"
                + " r.code=ar.role_code WHERE ar.account_id IN "
                    + IDS
                    + " ORDER BY r.name</script>")
    List<MemberRole> memberRoles(@Param("ids") List<String> ids);

    @Select(
            "<script>SELECT au.account_id,u.id,u.name,u.kind FROM iam_account_unit au JOIN iam_unit"
                + " u ON u.id=au.unit_id WHERE au.account_id IN "
                    + IDS
                    + " ORDER BY u.name</script>")
    List<MemberUnit> memberUnits(@Param("ids") List<String> ids);

    @Select(
            "SELECT r.code,r.name FROM iam_role r JOIN iam_account_role ar ON r.code=ar.role_code"
                + " WHERE ar.account_id=#{id} AND r.enabled ORDER BY r.code")
    List<RoleRef> activeRoles(String id);

    @Select("SELECT unit_id FROM iam_account_unit WHERE account_id=#{id}")
    List<String> unitIds(String id);

    String ACCOUNT_FILTER =
            """
 FROM iam_account a WHERE NOT a.deleted
 AND (#{scope}='ALL' OR a.id=#{actor}
    OR (#{scope}='UNIT' AND EXISTS(SELECT 1 FROM iam_account_unit x JOIN iam_account_unit y ON y.unit_id=x.unit_id WHERE x.account_id=a.id AND y.account_id=#{actor})))
 <if test='keyword != null and keyword != ""'> AND (a.display_name LIKE CONCAT('%',#{keyword},'%') OR a.username LIKE CONCAT('%',#{keyword},'%')) </if>
 <if test='role != null and role != ""'> AND EXISTS(SELECT 1 FROM iam_account_role ar WHERE ar.account_id=a.id AND ar.role_code=#{role}) </if>
 <if test='enabled != null'> AND a.enabled=#{enabled} </if>
""";

    @Select(
            "<script>SELECT a.id,a.username,a.display_name AS"
                + " name,a.phone,a.enabled,a.version,a.last_login,a.created_at "
                    + ACCOUNT_FILTER
                    + " ORDER BY a.created_at DESC,a.id LIMIT #{limit} OFFSET #{offset}</script>")
    List<AccountRow> accounts(
            String actor,
            String scope,
            String keyword,
            String role,
            Boolean enabled,
            int limit,
            long offset);

    @Select("<script>SELECT COUNT(*) " + ACCOUNT_FILTER + "</script>")
    long countAccounts(String actor, String scope, String keyword, String role, Boolean enabled);

    @Select(
            """
SELECT DISTINCT r.code,r.name FROM iam_role r JOIN iam_account_role ar ON ar.role_code=r.code
JOIN iam_account a ON a.id=ar.account_id WHERE NOT a.deleted AND (a.id=#{actor} OR
    (#{scope}='UNIT' AND EXISTS(SELECT 1 FROM iam_account_unit x JOIN iam_account_unit y ON y.unit_id=x.unit_id
        WHERE x.account_id=a.id AND y.account_id=#{actor}))) ORDER BY r.name
""")
    List<RoleRef> visibleRoles(String actor, String scope);

    @Select("SELECT id,name,kind FROM iam_unit ORDER BY kind,name")
    List<Unit> units();

    @Insert("INSERT INTO iam_unit(id,name,kind) VALUES(#{id},#{name},#{kind})")
    void insertUnit(Unit unit);

    @Select("SELECT code,name,builtin,enabled,version FROM iam_role ORDER BY builtin DESC,code")
    List<RoleRow> roles();

    @Select(
            "SELECT role_code,permission_code AS code,data_scope AS scope FROM iam_role_grant ORDER"
                + " BY role_code,permission_code")
    List<RoleGrant> grants();

    @Select(
            "SELECT DISTINCT ar.account_id FROM iam_account_role ar JOIN iam_account a ON"
                + " a.id=ar.account_id WHERE ar.role_code=#{code} AND NOT a.deleted")
    List<String> members(String code);

    @Insert(
            "INSERT INTO iam_role(code,name,builtin,enabled)"
                + " VALUES(#{code},#{name},FALSE,#{enabled})")
    void insertRole(String code, String name, boolean enabled);

    @Update(
            "UPDATE iam_role SET name=#{name},enabled=#{enabled},version=version+1 WHERE"
                + " code=#{code} AND version=#{version}")
    int editRole(String code, String name, boolean enabled, long version);

    @Delete("DELETE FROM iam_role WHERE code=#{code} AND NOT builtin AND version=#{version}")
    int deleteRole(String code, long version);

    @Delete("DELETE FROM iam_role_grant WHERE role_code=#{code}")
    void clearGrants(String code);

    @Insert(
            "INSERT INTO iam_role_grant(role_code,permission_code,data_scope)"
                + " VALUES(#{role},#{code},#{scope})")
    void grant(String role, String code, Scope scope);
}
