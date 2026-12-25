package com.rigour.mall.usecase.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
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
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class WechatLoginServiceTest {
    private static final WechatMiniProperties PROPS =
            new WechatMiniProperties("wx-app", "secret", "https://api.weixin.qq.com", 5, 10);
    private final MiniProgramClient mini = mock(MiniProgramClient.class);
    private final MemberAuth members = mock(MemberAuth.class);
    private final RedisTokenService tokens = mock(RedisTokenService.class);
    private final WechatMemberNameSync nameSync = mock(WechatMemberNameSync.class);

    @Test
    void bindsIdentityCreatesMemberAndIssuesTokenWithOpenId() {
        when(mini.jscode2session("code-1")).thenReturn(new MiniProgramClient.LoginIdentity("oOpen_1", "u_1"));
        var member = new MemberAuth.WechatMember(1001L, "UY1001", null, null, null, "ACTIVE", 1, true);
        when(members.loginByWechat(any())).thenReturn(member);
        when(nameSync.sync(member)).thenReturn(member);
        when(tokens.issueMiniToken(1001L, 1, "wx-app", "oOpen_1"))
                .thenReturn(new RedisTokenService.IssuedToken("token", "Bearer", 604800));

        var result = new WechatLoginService(PROPS, mini, members, tokens, nameSync).login("code-1");

        var identity = ArgumentCaptor.forClass(MemberAuth.WechatIdentity.class);
        verify(members).loginByWechat(identity.capture());
        verify(nameSync).sync(member);
        assertThat(identity.getValue()).isEqualTo(new MemberAuth.WechatIdentity("wx-app", "oOpen_1", "u_1"));
        assertThat(result.token().accessToken()).isEqualTo("token");
        assertThat(result.member().created()).isTrue();
    }

    @Test
    void mapsWechatFailuresAndRejectsMissingConfiguration() {
        var service = new WechatLoginService(PROPS, mini, members, tokens, nameSync);

        when(mini.jscode2session("bad")).thenThrow(WechatMiniException.invalidCode("40029"));
        assertThatThrownBy(() -> service.login("bad"))
                .isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).reason())
                        .isEqualTo(CustomerError.WECHAT_LOGIN_INVALID));

        when(mini.jscode2session("down")).thenThrow(WechatMiniException.unavailable("SYSTEM_ERROR", null));
        assertThatThrownBy(() -> service.login("down"))
                .isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).reason())
                        .isEqualTo(CustomerError.WECHAT_LOGIN_UNAVAILABLE));

        assertThatThrownBy(() -> service.login("  "))
                .isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).reason()).isNull());

        var disabled = new WechatLoginService(new WechatMiniProperties("wx-app", "", "https://api.weixin.qq.com", 5, 10),
                mini, members, tokens, nameSync);
        assertThatThrownBy(() -> disabled.login("code"))
                .isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).reason())
                        .isEqualTo(CustomerError.WECHAT_MINI_DISABLED));
        verify(mini, never()).jscode2session("  ");
    }
}
