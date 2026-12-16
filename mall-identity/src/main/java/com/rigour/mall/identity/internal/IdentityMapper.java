package com.rigour.mall.identity.internal;

import com.rigour.mall.identity.api.StaffPlatform.*;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
interface IdentityMapper {
    record DisplayName(long id, String name) {}

    List<DisplayName> displayNames(@org.apache.ibatis.annotations.Param("ids") java.util.Set<Long> ids);

    record AccountRow(
            long id,
            String username,
            String name,
            String phone,
            boolean enabled,
            long version,
            LocalDateTime lastLogin,
            LocalDateTime createdAt) {}

    record MemberRole(long accountId, String code, String name) {}

    record MemberUnit(long accountId, long id, String code, String name, String kind) {}

    record RoleRow(
            String code, String name, boolean builtin, boolean enabled, long version, String description) {}

    record RoleGrant(String roleCode, String code, Scope scope) {}

    Credentials credentials(@Param("username") String username);

    AccountRow account(@Param("id") long id);

    String lockAdministration();

    int countAllAccounts();

    Long unitIdByCode(@Param("code") String code);

    boolean loginTaken(@Param("username") String username, @Param("renameAction") String renameAction);

    void insertAccount(
            @Param("id") long id,
            @Param("username") String username,
            @Param("name") String name,
            @Param("phone") String phone,
            @Param("hash") String hash,
            @Param("status") String status);

    int editAccount(
            @Param("id") long id,
            @Param("version") long version,
            @Param("name") String name,
            @Param("phone") String phone,
            @Param("username") String username,
            @Param("status") String status);

    int status(
            @Param("id") long id,
            @Param("version") long version,
            @Param("status") String status);

    int deleteAccount(@Param("id") long id, @Param("version") long version);

    int password(
            @Param("id") long id,
            @Param("version") long version,
            @Param("hash") String hash);

    void loginSuccess(@Param("username") String username);

    void loginFailure(@Param("username") String username);

    void bindRole(@Param("accountId") long accountId, @Param("roleCode") String roleCode);

    void bindUnit(@Param("accountId") long accountId, @Param("unitId") long unitId);

    void clearRoles(@Param("accountId") long accountId);

    void clearUnits(@Param("accountId") long accountId);

    List<MemberRole> memberRoles(@Param("ids") List<Long> ids);

    List<MemberUnit> memberUnits(@Param("ids") List<Long> ids);

    List<RoleRef> activeRoles(@Param("accountId") long accountId);

    List<Long> unitIds(@Param("accountId") long accountId);

    List<AccountRow> accounts(
            @Param("actor") long actor,
            @Param("scope") String scope,
            @Param("keyword") String keyword,
            @Param("role") String role,
            @Param("status") String status,
            @Param("limit") int limit,
            @Param("offset") long offset);

    long countAccounts(
            @Param("actor") long actor,
            @Param("scope") String scope,
            @Param("keyword") String keyword,
            @Param("role") String role,
            @Param("status") String status);

    List<RoleFilter> visibleRoles(@Param("actor") long actor, @Param("scope") String scope);

    List<Unit> units();

    List<Long> enabledWarehouseUnits();

    int renameWarehouseUnit(@Param("id") long id, @Param("name") String name);

    void insertUnit(Unit unit);

    List<RoleRow> roles();

    List<RoleGrant> grants();

    List<Long> members(@Param("code") String code);

    void insertRole(
            @Param("id") long id,
            @Param("code") String code,
            @Param("name") String name,
            @Param("enabled") boolean enabled,
            @Param("description") String description);

    int editRole(
            @Param("code") String code,
            @Param("name") String name,
            @Param("enabled") boolean enabled,
            @Param("version") long version);

    int deleteRole(@Param("code") String code, @Param("version") long version);

    void clearGrants(@Param("code") String code);

    void grant(
            @Param("role") String role,
            @Param("code") String code,
            @Param("scope") Scope scope);
}
