package com.rigour.mall.identity.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.UserDirectory.UserItem;
import com.rigour.mall.identity.api.UserDirectory.UserStatus;
import com.rigour.mall.identity.api.UserDirectory.UserUpdateCommand;
import com.rigour.mall.identity.api.UserInvoiceReads;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class UserProfileTest {
    private final UserMapper mapper = mock(UserMapper.class);
    private final DatabaseUserDirectory users = new DatabaseUserDirectory(mapper, mock(UserInvoiceReads.class));
    private final UserItem user = mock(UserItem.class);

    UserProfileTest() {
        when(mapper.hasDirectoryDeletedAt()).thenReturn(true);
    }

    @Test
    void oldSchemaSupportsReadsAndRejectsDeletionUntilMigration() {
        when(mapper.hasDirectoryDeletedAt()).thenReturn(false, false, true);
        assertThatThrownBy(() -> users.get(1L)).hasMessageContaining("用户不存在");
        verify(mapper).selectById(1L, false);
        assertThatThrownBy(() -> users.delete(1L, 3L, 8L)).hasMessageContaining("V202612171455");
        assertThatThrownBy(() -> users.get(1L)).hasMessageContaining("用户不存在");
        verify(mapper).selectById(1L, true);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = "13900000001")
    void cannotSetOrReplaceVerifiedPhoneFromAdmin(String phone) {
        when(user.verifiedPhone()).thenReturn(phone);
        when(mapper.selectById(1L, true)).thenReturn(user);
        var change = new UserUpdateCommand("甲", "13900000002", null, null, null);
        assertThatThrownBy(() -> users.update(1L, 1L, change, 8L)).isInstanceOf(BizException.class)
                .hasMessageContaining("本人核验");
        verify(mapper).selectById(1L, true);
        verify(mapper).hasDirectoryDeletedAt();
        verifyNoMoreInteractions(mapper);
    }

    @Test
    void allowsMissingPhoneAndRemarkAndUsesVersionedStatusUpdates() {
        when(mapper.selectById(1L, true)).thenReturn(user);
        when(user.status()).thenReturn(UserStatus.ACTIVE);
        when(mapper.updateByVersion(1L, 1L, "甲", null, "ACTIVE", null, 8L, true)).thenReturn(1);
        users.update(1L, 1L, new UserUpdateCommand("甲", null, null, null, "  "), 8L);
        when(mapper.updateStatusByVersion(1L, 2L, "FROZEN", 8L, true)).thenReturn(1);
        users.updateStatus(1L, 2L, UserStatus.FROZEN, 8L);
        when(mapper.updateStatusByVersion(1L, 3L, "ACTIVE", 8L, true)).thenReturn(1);
        users.updateStatus(1L, 3L, UserStatus.ACTIVE, 8L);
        verify(mapper).updateByVersion(1L, 1L, "甲", null, "ACTIVE", null, 8L, true);
        verify(mapper).updateStatusByVersion(1L, 2L, "FROZEN", 8L, true);
        verify(mapper).updateStatusByVersion(1L, 3L, "ACTIVE", 8L, true);
    }

    @Test
    void directoryRemovalUsesRowVersionAndOperatorWithoutChangingAccountStatus() {
        when(mapper.selectById(1L, true)).thenReturn(user);
        when(mapper.deleteByVersion(1L, 3L, 8L)).thenReturn(1);
        assertThat(users.delete(1L, 3L, 8L)).isSameAs(user);
        verify(mapper).selectById(1L, true);
        verify(mapper).deleteByVersion(1L, 3L, 8L);
        verify(mapper).hasDirectoryDeletedAt();
        verifyNoMoreInteractions(mapper);
    }

    @Test
    void directoryRemovalRejectsInvalidMissingAndConcurrentRows() {
        assertThatThrownBy(() -> users.delete(1L, 0L, 8L)).isInstanceOfSatisfying(BizException.class,
                ex -> assertThat(ex.httpStatus()).isEqualTo(400));
        assertThatThrownBy(() -> users.delete(2L, 1L, 8L)).isInstanceOfSatisfying(BizException.class,
                ex -> assertThat(ex.httpStatus()).isEqualTo(404));
        when(mapper.selectById(1L, true)).thenReturn(user);
        assertThatThrownBy(() -> users.delete(1L, 1L, 8L)).isInstanceOfSatisfying(BizException.class,
                ex -> assertThat(ex.httpStatus()).isEqualTo(409));
        verify(mapper).selectById(2L, true);
        verify(mapper).selectById(1L, true);
        verify(mapper).deleteByVersion(1L, 1L, 8L);
        verify(mapper).hasDirectoryDeletedAt();
        verifyNoMoreInteractions(mapper);
    }
}
