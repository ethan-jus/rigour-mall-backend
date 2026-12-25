package com.rigour.mall.usecase.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.rigour.mall.config.RedisTokenService;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.CustomerError;
import com.rigour.mall.identity.api.MemberAuth;
import com.rigour.mall.integration.wechatpay.MiniProgramClient;
import com.rigour.mall.integration.wechatpay.WechatMiniException;
import com.rigour.mall.integration.wechatpay.WechatMiniProperties;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

class WechatPhoneServiceTest {
    private static final WechatMiniProperties PROPS =
            new WechatMiniProperties("wx-app", "secret", "https://api.weixin.qq.com", 5, 10);
    private static final LocalDateTime VERIFIED_AT = LocalDateTime.of(2026, 12, 22, 10, 0);
    private final MiniProgramClient mini = mock(MiniProgramClient.class);
    private final MemberAuth members = mock(MemberAuth.class);
    private final RedisTokenService tokens = mock(RedisTokenService.class);
    private final WechatMemberNameSync nameSync = mock(WechatMemberNameSync.class);

    @Test
    void writesPhoneToCurrentMemberAndRotatesToken() {
        when(mini.getPhoneNumber("phone-code"))
                .thenReturn(new MiniProgramClient.PhoneIdentity("13800138000", "86"));
        var member = new MemberAuth.WechatMember(1001L, "UY1001", null, "13800138000", VERIFIED_AT,
                "ACTIVE", 2, false);
        var named = new MemberAuth.WechatMember(1001L, "UY1001", "微信用户8000", "13800138000", VERIFIED_AT,
                "ACTIVE", 2, false);
        when(members.verifyPhone(1001L, "wx-app", "oOpen_1", "13800138000"))
                .thenReturn(new MemberAuth.PhoneVerification(member, false));
        when(nameSync.sync(member)).thenReturn(named);
        when(tokens.issueMiniToken(1001L, 2, "wx-app", "oOpen_1"))
                .thenReturn(new RedisTokenService.IssuedToken("new-token", "Bearer", 604800));

        var result = new WechatPhoneService(PROPS, mini, members, tokens, nameSync)
                .verifyPhone(1001L, "wx-app", "oOpen_1", "phone-code");

        assertThat(result.merged()).isFalse();
        assertThat(result.token().accessToken()).isEqualTo("new-token");
        assertThat(result.member().verifiedPhone()).isEqualTo("13800138000");
        assertThat(result.member().displayName()).isEqualTo("微信用户8000");
        assertThat(result.member().phoneVerifiedAt()).isEqualTo(VERIFIED_AT);
        verify(tokens).issueMiniToken(1001L, 2, "wx-app", "oOpen_1");
    }

    @Test
    void issuesTokenForMergedMemberWhenBindingMigrated() {
        when(mini.getPhoneNumber("phone-code"))
                .thenReturn(new MiniProgramClient.PhoneIdentity("13800138000", "86"));
        var owner = new MemberAuth.WechatMember(2002L, "UY2002", null, "13800138000", VERIFIED_AT,
                "ACTIVE", 4, false);
        var namedOwner = new MemberAuth.WechatMember(2002L, "UY2002", "王五", "13800138000", VERIFIED_AT,
                "ACTIVE", 4, false);
        when(members.verifyPhone(1001L, "wx-app", "oOpen_1", "13800138000"))
                .thenReturn(new MemberAuth.PhoneVerification(owner, true));
        when(nameSync.sync(owner)).thenReturn(namedOwner);
        when(tokens.issueMiniToken(2002L, 4, "wx-app", "oOpen_1"))
                .thenReturn(new RedisTokenService.IssuedToken("owner-token", "Bearer", 604800));

        var result = new WechatPhoneService(PROPS, mini, members, tokens, nameSync)
                .verifyPhone(1001L, "wx-app", "oOpen_1", "phone-code");

        assertThat(result.merged()).isTrue();
        assertThat(result.member().userId()).isEqualTo(2002L);
        assertThat(result.member().displayName()).isEqualTo("王五");
        assertThat(result.token().accessToken()).isEqualTo("owner-token");
    }

    @Test
    void mapsWechatFailuresWithoutWritingMember() {
        var service = new WechatPhoneService(PROPS, mini, members, tokens, nameSync);

        when(mini.getPhoneNumber("bad")).thenThrow(WechatMiniException.invalidCode("40029"));
        assertThatThrownBy(() -> service.verifyPhone(1001L, "wx-app", "oOpen_1", "bad"))
                .isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).reason())
                        .isEqualTo(CustomerError.WECHAT_PHONE_CODE_INVALID));

        when(mini.getPhoneNumber("hk")).thenThrow(WechatMiniException.invalidPhone());
        assertThatThrownBy(() -> service.verifyPhone(1001L, "wx-app", "oOpen_1", "hk"))
                .isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).reason())
                        .isEqualTo(CustomerError.WECHAT_PHONE_INVALID));

        when(mini.getPhoneNumber("down")).thenThrow(WechatMiniException.unavailable("SYSTEM_ERROR", null));
        assertThatThrownBy(() -> service.verifyPhone(1001L, "wx-app", "oOpen_1", "down"))
                .isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).reason())
                        .isEqualTo(CustomerError.WECHAT_PHONE_UNAVAILABLE));

        verify(members, never()).verifyPhone(anyLong(), any(), any(), any());
        verify(tokens, never()).issueMiniToken(anyLong(), anyLong(), any(), any());
    }

    @Test
    void rejectsLegacyTokenAndInvalidInputWithoutCallingWechat() {
        var service = new WechatPhoneService(PROPS, mini, members, tokens, nameSync);

        assertThatThrownBy(() -> service.verifyPhone(1001L, null, null, "code"))
                .isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).reason())
                        .isEqualTo(CustomerError.MEMBER_WECHAT_BINDING_MISSING));
        assertThatThrownBy(() -> service.verifyPhone(1001L, "other-app", "oOpen_1", "code"))
                .isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).reason())
                        .isEqualTo(CustomerError.MEMBER_WECHAT_BINDING_MISSING));
        assertThatThrownBy(() -> service.verifyPhone(1001L, "wx-app", "oOpen_1", "  "))
                .isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).reason()).isNull());
        verify(mini, never()).getPhoneNumber(any());

        var disabled = new WechatPhoneService(new WechatMiniProperties("wx-app", "", "https://api.weixin.qq.com",
                5, 10), mini, members, tokens, nameSync);
        assertThatThrownBy(() -> disabled.verifyPhone(1001L, "wx-app", "oOpen_1", "code"))
                .isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).reason())
                        .isEqualTo(CustomerError.WECHAT_MINI_DISABLED));
    }
}
