package com.rigour.mall.usecase.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.rigour.mall.customer.api.CheckoutCustomerReads;
import com.rigour.mall.identity.api.MemberAuth;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

class WechatMemberNameSyncTest {
    private static final LocalDateTime VERIFIED_AT = LocalDateTime.of(2026, 12, 25, 10, 0);
    private final CheckoutCustomerReads customers = mock(CheckoutCustomerReads.class);
    private final MemberAuth members = mock(MemberAuth.class);
    private final WechatMemberNameSync sync = new WechatMemberNameSync(customers, members);

    @Test
    void setsClubMemberNameWhenDisplayNameIsBlank() {
        var member = member(null, "13800138000");
        when(customers.preferredMemberName(1001L, "13800138000")).thenReturn("  张三  ");
        when(members.updateDisplayNameIfReplaceable(1001L, "张三", "微信用户8000")).thenReturn(true);

        var updated = sync.sync(member);

        assertThat(updated.displayName()).isEqualTo("张三");
        verify(members).updateDisplayNameIfReplaceable(1001L, "张三", "微信用户8000");
    }

    @Test
    void setsDefaultNameWithLastFourDigitsWhenNotClubMember() {
        var member = member("   ", "13800138000");
        when(customers.preferredMemberName(1001L, "13800138000")).thenReturn(null);
        when(members.updateDisplayNameIfReplaceable(1001L, "微信用户8000", "微信用户8000")).thenReturn(true);

        var updated = sync.sync(member);

        assertThat(updated.displayName()).isEqualTo("微信用户8000");
        verify(members).updateDisplayNameIfReplaceable(1001L, "微信用户8000", "微信用户8000");
    }

    @Test
    void upgradesDefaultNameToClubMemberName() {
        var member = member("微信用户8000", "13800138000");
        when(customers.preferredMemberName(1001L, "13800138000")).thenReturn("李四");
        when(members.updateDisplayNameIfReplaceable(1001L, "李四", "微信用户8000")).thenReturn(true);

        var updated = sync.sync(member);

        assertThat(updated.displayName()).isEqualTo("李四");
        verify(members).updateDisplayNameIfReplaceable(1001L, "李四", "微信用户8000");
    }

    @Test
    void keepsCustomNameWithoutQueryingClubs() {
        var member = member("自定义姓名", "13800138000");

        var updated = sync.sync(member);

        assertThat(updated.displayName()).isEqualTo("自定义姓名");
        verify(customers, never()).preferredMemberName(anyLong(), any());
        verify(members, never()).updateDisplayNameIfReplaceable(anyLong(), any(), any());
    }

    @Test
    void keepsDefaultNameWhenStillNotClubMember() {
        var member = member("微信用户8000", "13800138000");
        when(customers.preferredMemberName(1001L, "13800138000")).thenReturn(" ");

        var updated = sync.sync(member);

        assertThat(updated.displayName()).isEqualTo("微信用户8000");
        verify(members, never()).updateDisplayNameIfReplaceable(anyLong(), any(), any());
    }

    @Test
    void keepsExistingSnapshotWhenConditionalUpdateLostRace() {
        var member = member(null, "13800138000");
        when(customers.preferredMemberName(1001L, "13800138000")).thenReturn("张三");
        when(members.updateDisplayNameIfReplaceable(1001L, "张三", "微信用户8000")).thenReturn(false);

        var updated = sync.sync(member);

        assertThat(updated.displayName()).isNull();
    }

    @Test
    void skipsWhenPhoneIsMissing() {
        var member = member(null, null);

        var updated = sync.sync(member);

        assertThat(updated).isSameAs(member);
        verify(customers, never()).preferredMemberName(anyLong(), any());
    }

    private static MemberAuth.WechatMember member(String displayName, String phone) {
        return new MemberAuth.WechatMember(1001L, "UY1001", displayName, phone, VERIFIED_AT, "ACTIVE", 2, false);
    }
}
