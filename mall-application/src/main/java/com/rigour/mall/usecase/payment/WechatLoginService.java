package com.rigour.mall.usecase.payment;

import com.rigour.mall.config.RedisTokenService;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.CustomerError;
import com.rigour.mall.identity.api.MemberAuth;
import com.rigour.mall.integration.wechatpay.MiniProgramClient;
import com.rigour.mall.integration.wechatpay.WechatMiniException;
import com.rigour.mall.integration.wechatpay.WechatMiniProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** 微信小程序登录：用一次性 code 换 openid，按绑定查找或建档会员并签发小程序令牌。 */
@Service
public class WechatLoginService {
    private static final Logger LOG = LoggerFactory.getLogger(WechatLoginService.class);

    private final WechatMiniProperties properties;
    private final MiniProgramClient mini;
    private final MemberAuth members;
    private final RedisTokenService tokens;
    private final WechatMemberNameSync nameSync;

    public record Result(RedisTokenService.IssuedToken token, MemberAuth.WechatMember member) {}

    WechatLoginService(WechatMiniProperties properties, MiniProgramClient mini, MemberAuth members,
                       RedisTokenService tokens, WechatMemberNameSync nameSync) {
        this.properties = properties;
        this.mini = mini;
        this.members = members;
        this.tokens = tokens;
        this.nameSync = nameSync;
    }

    public Result login(String code) {
        if (!properties.ready()) {
            throw CustomerError.WECHAT_MINI_DISABLED.exception();
        }
        if (code == null || code.isBlank() || code.length() > 128) {
            throw BizException.badRequest("code", "微信登录凭证无效");
        }
        MiniProgramClient.LoginIdentity identity;
        try {
            identity = mini.jscode2session(code);
        } catch (WechatMiniException error) {
            throw switch (error.kind()) {
                case INVALID_CODE -> CustomerError.WECHAT_LOGIN_INVALID.exception();
                case DISABLED -> CustomerError.WECHAT_MINI_DISABLED.exception();
                case INVALID_PHONE, UNAVAILABLE -> {
                    LOG.warn("微信登录上游失败，code={}", error.upstreamCode());
                    yield CustomerError.WECHAT_LOGIN_UNAVAILABLE.exception();
                }
            };
        }
        var member = nameSync.sync(members.loginByWechat(
                new MemberAuth.WechatIdentity(properties.appId(), identity.openId(), identity.unionId())));
        var token = tokens.issueMiniToken(member.userId(), member.version(), properties.appId(), identity.openId());
        return new Result(token, member);
    }
}
