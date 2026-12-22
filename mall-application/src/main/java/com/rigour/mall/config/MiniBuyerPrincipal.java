package com.rigour.mall.config;

/**
 * 当前请求已认证的小程序会员及签发该会话的微信身份。
 *
 * @param userId 经过小程序会话与当前会员状态校验的会员主键
 * @param appId 会话签发时认证的小程序 AppID，历史令牌为空
 * @param openId 会话签发时认证的微信 OpenID，历史令牌为空
 */
public record MiniBuyerPrincipal(long userId, String appId, String openId) {
    public MiniBuyerPrincipal(long userId) {
        this(userId, null, null);
    }
}
