package com.rigour.mall.identity.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.identity.api.CustomerError;
import com.rigour.mall.identity.api.MemberAuth;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

class DatabaseMemberAuthTest {
    private static final String APP_ID = "wx-app";
    private static final String OPEN_ID = "oOpen_1";
    private static final String PHONE = "13800138000";
    private static final LocalDateTime VERIFIED_AT = LocalDateTime.of(2026, 12, 22, 10, 0);

    private final MemberAuthMapper mapper = mock(MemberAuthMapper.class);
    private final DatabaseMemberAuth auth = new DatabaseMemberAuth(mapper, IdGenerator.randomNode(), noopTx());

    @Test
    void writesPhoneToCurrentMemberWhenUnclaimed() {
        var current = row(1001L, null, null, "ACTIVE", 1);
        var updated = row(1001L, PHONE, VERIFIED_AT, "ACTIVE", 2);
        when(mapper.findUserIdByPhone(PHONE)).thenReturn(null);
        when(mapper.lockUser(1001L)).thenReturn(current, updated);
        when(mapper.lockBinding(APP_ID, OPEN_ID)).thenReturn(new MemberAuthMapper.BindingRow(11L, 1001L, "BOUND"));
        when(mapper.verifyPhone(1001L, PHONE)).thenReturn(1);

        var result = auth.verifyPhone(1001L, APP_ID, OPEN_ID, PHONE);

        assertThat(result.merged()).isFalse();
        assertThat(result.member().userId()).isEqualTo(1001L);
        assertThat(result.member().verifiedPhone()).isEqualTo(PHONE);
        assertThat(result.member().phoneVerifiedAt()).isEqualTo(VERIFIED_AT);
        assertThat(result.member().version()).isEqualTo(2);
        verify(mapper, never()).moveBinding(anyLong(), anyLong());
        verify(mapper, never()).bumpVersion(anyLong());
    }

    @Test
    void migratesBindingToPhoneOwnerAndInvalidatesOriginalMember() {
        var current = row(1001L, null, null, "ACTIVE", 1);
        var owner = row(2002L, PHONE, null, "ACTIVE", 2);
        var merged = row(2002L, PHONE, VERIFIED_AT, "ACTIVE", 3);
        when(mapper.findUserIdByPhone(PHONE)).thenReturn(2002L);
        when(mapper.lockUser(1001L)).thenReturn(current);
        when(mapper.lockUser(2002L)).thenReturn(owner, merged);
        when(mapper.lockBinding(APP_ID, OPEN_ID)).thenReturn(new MemberAuthMapper.BindingRow(11L, 1001L, "BOUND"));
        when(mapper.countOtherBindingsForUser(2002L, 11L, APP_ID)).thenReturn(0);
        when(mapper.moveBinding(11L, 2002L)).thenReturn(1);
        when(mapper.verifyPhone(2002L, PHONE)).thenReturn(1);
        when(mapper.bumpVersion(1001L)).thenReturn(1);

        var result = auth.verifyPhone(1001L, APP_ID, OPEN_ID, PHONE);

        assertThat(result.merged()).isTrue();
        assertThat(result.member().userId()).isEqualTo(2002L);
        assertThat(result.member().phoneVerifiedAt()).isEqualTo(VERIFIED_AT);
        assertThat(result.member().version()).isEqualTo(3);
        var order = inOrder(mapper);
        order.verify(mapper).lockUser(1001L);
        order.verify(mapper).lockUser(2002L);
        order.verify(mapper).lockBinding(APP_ID, OPEN_ID);
        order.verify(mapper).moveBinding(11L, 2002L);
        order.verify(mapper).verifyPhone(2002L, PHONE);
        order.verify(mapper).bumpVersion(1001L);
        verify(mapper, never()).verifyPhone(1001L, PHONE);
    }

    @Test
    void locksMemberRowsInAscendingIdOrderRegardlessOfCurrentMember() {
        var owner = row(1001L, PHONE, VERIFIED_AT, "ACTIVE", 2);
        var current = row(2002L, null, null, "ACTIVE", 1);
        var mergedOwner = row(1001L, PHONE, VERIFIED_AT, "ACTIVE", 3);
        when(mapper.findUserIdByPhone(PHONE)).thenReturn(1001L);
        when(mapper.lockUser(1001L)).thenReturn(owner, mergedOwner);
        when(mapper.lockUser(2002L)).thenReturn(current);
        when(mapper.lockBinding(APP_ID, OPEN_ID)).thenReturn(new MemberAuthMapper.BindingRow(11L, 2002L, "BOUND"));
        when(mapper.countOtherBindingsForUser(1001L, 11L, APP_ID)).thenReturn(0);
        when(mapper.moveBinding(11L, 1001L)).thenReturn(1);
        when(mapper.verifyPhone(1001L, PHONE)).thenReturn(1);
        when(mapper.bumpVersion(2002L)).thenReturn(1);

        var result = auth.verifyPhone(2002L, APP_ID, OPEN_ID, PHONE);

        assertThat(result.merged()).isTrue();
        assertThat(result.member().userId()).isEqualTo(1001L);
        var order = inOrder(mapper);
        order.verify(mapper).lockUser(1001L);
        order.verify(mapper).lockUser(2002L);
    }

    @Test
    void rejectsFrozenPhoneOwner() {
        prepareMerge(row(1001L, null, null, "ACTIVE", 1), row(2002L, PHONE, null, "FROZEN", 2));

        assertThatThrownBy(() -> auth.verifyPhone(1001L, APP_ID, OPEN_ID, PHONE))
                .isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).reason())
                        .isEqualTo(CustomerError.MEMBER_FROZEN));
        verify(mapper, never()).moveBinding(anyLong(), anyLong());
    }

    @Test
    void rejectsOwnerWithOtherBoundWechatInSameApp() {
        prepareMerge(row(1001L, null, null, "ACTIVE", 1), row(2002L, PHONE, null, "ACTIVE", 2));
        when(mapper.countOtherBindingsForUser(2002L, 11L, APP_ID)).thenReturn(1);

        assertThatThrownBy(() -> auth.verifyPhone(1001L, APP_ID, OPEN_ID, PHONE))
                .isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).reason())
                        .isEqualTo(CustomerError.WECHAT_BINDING_CONFLICT));
        verify(mapper, never()).moveBinding(anyLong(), anyLong());
        verify(mapper, never()).verifyPhone(anyLong(), any());
    }

    @Test
    void rejectsCurrentMemberWithAnotherVerifiedPhone() {
        prepareMerge(row(1001L, "13900139000", VERIFIED_AT, "ACTIVE", 1),
                row(2002L, PHONE, null, "ACTIVE", 2));

        assertThatThrownBy(() -> auth.verifyPhone(1001L, APP_ID, OPEN_ID, PHONE))
                .isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).reason())
                        .isEqualTo(CustomerError.MEMBER_PHONE_CHANGE_CONFLICT));
        verify(mapper, never()).moveBinding(anyLong(), anyLong());
    }

    @Test
    void rejectsMissingOrReassignedBinding() {
        var current = row(1001L, null, null, "ACTIVE", 1);
        when(mapper.findUserIdByPhone(PHONE)).thenReturn(null);
        when(mapper.lockUser(1001L)).thenReturn(current);
        when(mapper.lockBinding(APP_ID, OPEN_ID)).thenReturn(new MemberAuthMapper.BindingRow(11L, 2002L, "BOUND"));

        assertThatThrownBy(() -> auth.verifyPhone(1001L, APP_ID, OPEN_ID, PHONE))
                .isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).reason())
                        .isEqualTo(CustomerError.MEMBER_WECHAT_BINDING_MISSING));
        verify(mapper, never()).verifyPhone(anyLong(), any());
    }

    @Test
    void retriesOnceAfterDuplicatePhoneKeyThenMerges() {
        var current = row(1001L, null, null, "ACTIVE", 1);
        var owner = row(2002L, PHONE, null, "ACTIVE", 2);
        var merged = row(2002L, PHONE, VERIFIED_AT, "ACTIVE", 3);
        // 首次未发现归属，写手机号触发唯一键冲突；重试时读到既有会员并走迁移。
        when(mapper.findUserIdByPhone(PHONE)).thenReturn(null, null, 2002L);
        when(mapper.lockUser(1001L)).thenReturn(current);
        when(mapper.lockUser(2002L)).thenReturn(owner, merged);
        when(mapper.lockBinding(APP_ID, OPEN_ID)).thenReturn(new MemberAuthMapper.BindingRow(11L, 1001L, "BOUND"));
        when(mapper.verifyPhone(1001L, PHONE)).thenThrow(new DuplicateKeyException("uk_identity_user_verified_phone"));
        when(mapper.countOtherBindingsForUser(2002L, 11L, APP_ID)).thenReturn(0);
        when(mapper.moveBinding(11L, 2002L)).thenReturn(1);
        when(mapper.verifyPhone(2002L, PHONE)).thenReturn(1);
        when(mapper.bumpVersion(1001L)).thenReturn(1);

        var result = auth.verifyPhone(1001L, APP_ID, OPEN_ID, PHONE);

        assertThat(result.merged()).isTrue();
        assertThat(result.member().userId()).isEqualTo(2002L);
        verify(mapper).moveBinding(11L, 2002L);
    }

    @Test
    void rejectsInvalidPhoneAndBindingArguments() {
        assertThatThrownBy(() -> auth.verifyPhone(1001L, APP_ID, OPEN_ID, "12345"))
                .isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).reason())
                        .isEqualTo(CustomerError.WECHAT_PHONE_INVALID));
        assertThatThrownBy(() -> auth.verifyPhone(1001L, APP_ID, null, PHONE))
                .isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).reason())
                        .isEqualTo(CustomerError.MEMBER_WECHAT_BINDING_MISSING));
        verify(mapper, never()).findUserIdByPhone(any());
    }

    @Test
    void updatesDisplayNameWithTrimmedValuesAndValidatesInput() {
        when(mapper.updateDisplayNameIfReplaceable(1001L, "张三", "微信用户8000")).thenReturn(1);

        assertThat(auth.updateDisplayNameIfReplaceable(1001L, "  张三  ", "  微信用户8000  ")).isTrue();
        assertThat(auth.updateDisplayNameIfReplaceable(1001L, "   ", "微信用户8000")).isFalse();
        assertThat(auth.updateDisplayNameIfReplaceable(0L, "张三", null)).isFalse();
        assertThat(auth.updateDisplayNameIfReplaceable(1001L, "a".repeat(129), null)).isFalse();
        verify(mapper).updateDisplayNameIfReplaceable(1001L, "张三", "微信用户8000");
    }

    private void prepareMerge(MemberAuthMapper.MemberRow current, MemberAuthMapper.MemberRow owner) {
        when(mapper.findUserIdByPhone(PHONE)).thenReturn(owner.id());
        when(mapper.lockUser(1001L)).thenReturn(current);
        when(mapper.lockUser(2002L)).thenReturn(owner);
        when(mapper.lockBinding(APP_ID, OPEN_ID)).thenReturn(new MemberAuthMapper.BindingRow(11L, 1001L, "BOUND"));
    }

    private static MemberAuthMapper.MemberRow row(long id, String phone, LocalDateTime verifiedAt,
                                                  String status, long version) {
        return new MemberAuthMapper.MemberRow(id, "UY" + id, null, phone, verifiedAt, status, version);
    }

    private static PlatformTransactionManager noopTx() {
        return new AbstractPlatformTransactionManager() {
            @Override
            protected Object doGetTransaction() {
                return new Object();
            }

            @Override
            protected void doBegin(Object transaction, TransactionDefinition definition) {}

            @Override
            protected void doCommit(DefaultTransactionStatus status) {}

            @Override
            protected void doRollback(DefaultTransactionStatus status) {}
        };
    }
}
