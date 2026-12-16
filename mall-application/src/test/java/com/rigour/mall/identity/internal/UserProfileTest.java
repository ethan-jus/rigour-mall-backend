package com.rigour.mall.identity.internal;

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

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = "13900000001")
    void cannotSetOrReplaceVerifiedPhoneFromAdmin(String phone) {
        when(user.verifiedPhone()).thenReturn(phone);
        when(mapper.selectById(1L)).thenReturn(user);
        var change = new UserUpdateCommand("甲", "13900000002", null, null, null);
        assertThatThrownBy(() -> users.update(1L, 1L, change, 8L)).isInstanceOf(BizException.class)
                .hasMessageContaining("本人核验");
        verify(mapper).selectById(1L);
        verifyNoMoreInteractions(mapper);
    }

    @Test
    void allowsMissingPhoneAndRemarkAndUsesVersionedStatusUpdates() {
        when(mapper.selectById(1L)).thenReturn(user);
        when(user.status()).thenReturn(UserStatus.ACTIVE);
        when(mapper.updateByVersion(1L, 1L, "甲", null, "ACTIVE", null, 8L)).thenReturn(1);
        users.update(1L, 1L, new UserUpdateCommand("甲", null, null, null, "  "), 8L);
        when(mapper.updateStatusByVersion(1L, 2L, "FROZEN", 8L)).thenReturn(1);
        users.updateStatus(1L, 2L, UserStatus.FROZEN, 8L);
        when(mapper.updateStatusByVersion(1L, 3L, "ACTIVE", 8L)).thenReturn(1);
        users.updateStatus(1L, 3L, UserStatus.ACTIVE, 8L);
        verify(mapper).updateByVersion(1L, 1L, "甲", null, "ACTIVE", null, 8L);
        verify(mapper).updateStatusByVersion(1L, 2L, "FROZEN", 8L);
        verify(mapper).updateStatusByVersion(1L, 3L, "ACTIVE", 8L);
    }
}
