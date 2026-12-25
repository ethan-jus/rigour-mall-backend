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

/**
 * 微信手机号快速验证：用一次性 code 换取手机号并写入或合并会员档案，
 * 事务提交后按最终会员版本签发新令牌（旧令牌因版本递增立即失效）。
 */
@Service
public class WechatPhoneService {
    private static final Logger LOG = LoggerFactory.getLogger(WechatPhoneService.class);

    private final WechatMiniProperties properties;
    private final MiniProgramClient mini;
    private final MemberAuth members;
    private final RedisTokenService tokens;
    private final WechatMemberNameSync nameSync;

    public record Result(RedisTokenService.IssuedToken token, MemberAuth.WechatMember member, boolean merged) {}

    WechatPhoneService(WechatMiniProperties properties, MiniProgramClient mini, MemberAuth members,
                       RedisTokenService tokens, WechatMemberNameSync nameSync) {
        this.properties = properties;
        this.mini = mini;
        this.members = members;
        this.tokens = tokens;
        this.nameSync = nameSync;
    }

    public Result verifyPhone(long userId, String appId, String openId, String code) {
        if (!properties.ready()) {
            throw CustomerError.WECHAT_MINI_DISABLED.exception();
        }
        if (appId == null || openId == null || openId.isBlank() || !appId.equals(properties.appId())) {
            throw CustomerError.MEMBER_WECHAT_BINDING_MISSING.exception();
        }
        if (code == null || code.isBlank() || code.length() > 128) {
            throw BizException.badRequest("code", "手机号授权凭证无效");
        }
        MiniProgramClient.PhoneIdentity phone;
        try {
            phone = mini.getPhoneNumber(code);
        } catch (WechatMiniException error) {
            throw switch (error.kind()) {
                case INVALID_CODE -> CustomerError.WECHAT_PHONE_CODE_INVALID.exception();
                case INVALID_PHONE -> CustomerError.WECHAT_PHONE_INVALID.exception();
                case DISABLED -> CustomerError.WECHAT_MINI_DISABLED.exception();
                case UNAVAILABLE -> {
                    LOG.warn("微信手机号验证上游失败，code={}", error.upstreamCode());
                    yield CustomerError.WECHAT_PHONE_UNAVAILABLE.exception();
                }
            };
        }
        var verified = members.verifyPhone(userId, appId, openId, phone.purePhoneNumber());
        var member = nameSync.sync(verified.member());
        var token = tokens.issueMiniToken(member.userId(), member.version(), appId, openId);
        return new Result(token, member, verified.merged());
    }
}
