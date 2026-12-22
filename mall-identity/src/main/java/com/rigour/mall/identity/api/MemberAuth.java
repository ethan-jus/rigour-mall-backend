package com.rigour.mall.identity.api;

/** 会员微信登录与身份绑定的写入口。 */
public interface MemberAuth {
    /** 经微信服务端核验后的身份。 */
    record WechatIdentity(String appId, String openId, String unionId) {}

    /** 登录后会员主档快照；version 为当前会话签发依据。 */
    record WechatMember(long userId, String userNo, String displayName, String verifiedPhone, String status,
                        long version, boolean created) {}

    /**
     * 按微信绑定查找会员；同一 (appId, openId) 首次登录自动建档并绑定，冻结会员拒绝登录。
     * 并发首次登录通过绑定唯一键收敛为同一会员。
     */
    WechatMember loginByWechat(WechatIdentity identity);
}
