package com.rigour.mall.identity.internal;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.identity.api.StaffPlatform.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.*;

class AccountCreationTest {
    private final IdentityMapper db = mock(IdentityMapper.class);
    private final IdGenerator ids = mock(IdGenerator.class);
    private final AuditMapper audit = mock(AuditMapper.class);
    private final PasswordEncoder encoder = mock(PasswordEncoder.class);
    private final DatabaseStaffPlatform staff = spy(new DatabaseStaffPlatform(
            db, mock(NavigationMapper.class), audit, encoder, ids));
    private final Map<String, Scope> permissions = new HashMap<>();
    private final Access access = new Access(1, "editor", "编辑员", 1, false, List.of(),
            Set.of(9L), Set.of(), permissions);
    private final Actor actor = new Actor(access, "");

    @BeforeEach
    void setUp() {
        permissions.put("accounts.create", Scope.ALL);
        doReturn(access).when(staff).access("editor");
        when(db.roles()).thenReturn(List.of(new IdentityMapper.RoleRow("TEAM", "团队", false, true, 1, null)));
        when(db.units()).thenReturn(List.of(new Unit(9, "A", "甲", "DEPARTMENT"),
                new Unit(10, "B", "乙", "DEPARTMENT")));
        when(ids.nextId()).thenReturn(20L);
        when(encoder.encode(anyString())).thenReturn("encoded");
    }

    private AccountInput input(Boolean enabled, Long... units) {
        return new AccountInput("tester", "员工", null, "Test" + UUID.randomUUID().toString().substring(0, 8) + "1",
                Set.of("TEAM"), Set.of(units), 0L, enabled);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(booleans = true)
    void defaultsToEnabledWithoutStatusPermission(Boolean enabled) {
        staff.createAccount(actor, input(enabled));
        verify(db).insertAccount(20, "tester", "员工", null, "encoded", "ENABLED", 1L);
    }

    @Test
    void writesDisabledOnInitialInsertWithoutChangingVersion() {
        permissions.put("accounts.status", Scope.ALL);
        staff.createAccount(actor, input(false));
        verify(db).insertAccount(20, "tester", "员工", null, "encoded", "DISABLED", 1L);
        verify(db, never()).status(anyLong(), anyLong(), anyString(), anyLong());
    }

    @Test
    void rejectsDisabledWhenMissingPermissionOrOutsideScope() {
        assertThatThrownBy(() -> staff.createAccount(actor, input(false))).isInstanceOf(Problem.class);
        permissions.put("accounts.status", Scope.UNIT);
        assertThatThrownBy(() -> staff.createAccount(actor, input(false))).isInstanceOf(Problem.class);
        assertThatThrownBy(() -> staff.createAccount(actor, input(false, 9L, 10L))).isInstanceOf(Problem.class);
        verify(db, never()).insertAccount(anyLong(), any(), any(), any(), any(), any(), anyLong());
        staff.createAccount(actor, input(false, 9L));
        verify(db).insertAccount(20, "tester", "员工", null, "encoded", "DISABLED", 1L);
    }

    private AccountInput edit(String username, Boolean enabled) {
        permissions.put("accounts.edit", Scope.ALL);
        when(db.account(20)).thenReturn(new IdentityMapper.AccountRow(
                20, "tester", "员工", null, true, 3, null, null));
        when(db.memberRoles(List.of(20L))).thenReturn(List.of(new IdentityMapper.MemberRole(20, "TEAM", "团队")));
        when(db.memberUnits(List.of(20L))).thenReturn(List.of(new IdentityMapper.MemberUnit(20, 9, "A", "甲", "DEPARTMENT")));
        return new AccountInput(username, "员工", null, null, Set.of("TEAM"), Set.of(9L), 3L, enabled);
    }

    @Test
    void renameAndStatusUseOneVersionAndRetainAssignments() {
        permissions.put("accounts.status", Scope.UNIT);
        when(db.editAccount(20, 3, "员工", null, "renamed", "DISABLED", 1L)).thenReturn(1);
        staff.editAccount(actor, 20, edit("Renamed", false));
        verify(db).editAccount(20, 3, "员工", null, "renamed", "DISABLED", 1L);
        verify(db, never()).clearUnits(anyLong());
        verify(db, never()).clearRoles(anyLong());
        verify(audit).insert(anyLong(), any(), any(), any(), eq("账号管理"), eq("修改登录账号"),
                eq("tester"), eq("SUCCESS"), any(), contains("renamed"));
    }

    @Test
    void rejectsUnauthorizedStatusAndTakenLoginBeforeWrite() {
        assertThatThrownBy(() -> staff.editAccount(actor, 20, edit("tester", false)))
                .isInstanceOf(Problem.class).hasMessageContaining("启停");
        when(db.loginTaken("old", "修改登录账号")).thenReturn(true);
        assertThatThrownBy(() -> staff.editAccount(actor, 20, edit("old", true)))
                .isInstanceOf(Problem.class).hasMessageContaining("已使用");
        verify(db, never()).editAccount(anyLong(), anyLong(), any(), any(), any(), any(), anyLong());
    }

    @Test
    void unchangedLoginAndStatusDoNotRotateCredentials() {
        when(db.editAccount(20, 3, "员工", null, null, null, 1L)).thenReturn(1);
        staff.editAccount(actor, 20, edit("tester", true));
        verify(db).editAccount(20, 3, "员工", null, null, null, 1L);
    }
}
