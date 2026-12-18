package com.rigour.mall.identity.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.identity.api.StaffPlatform.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;

class RoleCreationTest {
    private final IdentityMapper db = mock(IdentityMapper.class);
    private final NavigationMapper nav = mock(NavigationMapper.class);
    private final IdGenerator ids = mock(IdGenerator.class);
    private final DatabaseStaffPlatform staff = new DatabaseStaffPlatform(
            db, nav, mock(AuditMapper.class), mock(PasswordEncoder.class), ids);
    private Actor actor;

    @BeforeEach
    void setUp() {
        when(ids.nextId()).thenReturn(123L);
        when(db.credentials("editor")).thenReturn(new Credentials(1, "editor", null, 1, true, false));
        when(db.account(1)).thenReturn(new IdentityMapper.AccountRow(
                1, "editor", "编辑员", null, true, 1, null, null));
        when(nav.menus()).thenReturn(List.of(
                new Menu(1, null, "角色", "", "roles", "/roles", 0, true, "STATIC", 1),
                new Menu(2, null, "账号", "", "accounts", "/accounts", 1, true, "STATIC", 1)));
        when(nav.capabilities()).thenReturn(List.of(
                new Capability("roles", "角色", null, "Roles", 0, "GLOBAL"),
                new Capability("roles.create", "新增角色", "roles", null, 1, "GLOBAL"),
                new Capability("accounts", "账号", null, "Accounts", 2, "ASSIGNED"),
                new Capability("accounts.edit", "编辑账号", "accounts", null, 3, "ASSIGNED")));
        when(nav.effectiveGrants(1)).thenReturn(List.of(
                new Grant("roles", Scope.ALL), new Grant("roles.create", Scope.ALL),
                new Grant("accounts", Scope.UNIT), new Grant("accounts.edit", Scope.UNIT)));
        when(db.roles()).thenReturn(List.of(
                new IdentityMapper.RoleRow("TEAM", "团队", false, true, 1, null),
                new IdentityMapper.RoleRow("DISABLED", "停用", false, false, 1, null),
                new IdentityMapper.RoleRow("SUPER_ADMIN", "超管", true, true, 1, null),
                new IdentityMapper.RoleRow("WIDE", "全局", false, true, 1, null)));
        when(db.grants()).thenReturn(List.of(
                new IdentityMapper.RoleGrant("TEAM", "accounts", Scope.UNIT),
                new IdentityMapper.RoleGrant("TEAM", "accounts.edit", Scope.UNIT),
                new IdentityMapper.RoleGrant("WIDE", "accounts", Scope.ALL)));
        actor = new Actor(staff.access("editor"), "");
    }

    @Test
    void generatesCodeAndStartsEmpty() {
        var result = staff.saveRole(actor, null, new RoleInput(null, "新角色", true, null, null, " ", null));
        assertThat(result).isEqualTo(new RoleRef("ROLE_123", "新角色"));
        verify(db).insertRole(123, result.code(), result.name(), true, null, 1L);
        verify(db, never()).grant(anyString(), anyString(), any(), anyLong());
    }

    @Test
    void copiesSavedPageButtonAndScopeOnlyToNewRole() {
        var input = new RoleInput(null, "新角色", true, null, List.of(), " 职责说明 ", "TEAM");
        var result = staff.saveRole(actor, null, input);
        verify(db).insertRole(123, result.code(), result.name(), true, "职责说明", 1L);
        verify(db).grant(result.code(), "accounts", Scope.UNIT, 1L);
        verify(db).grant(result.code(), "accounts.edit", Scope.UNIT, 1L);
        verify(db, never()).clearGrants("TEAM");
    }

    @ParameterizedTest
    @ValueSource(strings = {"SUPER_ADMIN", "DISABLED", "WIDE", "MISSING"})
    void rejectsUnavailableSource(String source) {
        var input = new RoleInput(null, "新角色", true, null, List.of(), null, source);
        assertThatThrownBy(() -> staff.saveRole(actor, null, input)).isInstanceOf(Problem.class);
        verify(db, never()).insertRole(anyLong(), anyString(), anyString(), anyBoolean(), any(), anyLong());
    }
}
