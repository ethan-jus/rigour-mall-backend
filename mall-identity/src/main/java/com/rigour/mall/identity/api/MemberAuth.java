package com.rigour.mall.identity.api;

import java.time.LocalDateTime;

/** 会员微信登录、手机号核验与身份绑定的写入口。 */
public interface MemberAuth {
    /** 经微信服务端核验后的身份。 */
    record WechatIdentity(String appId, String openId, String unionId) {}

    /** 登录或核验后会员主档快照；version 为当前会话签发依据。 */
    record WechatMember(long userId, String userNo, String displayName, String verifiedPhone,
                        LocalDateTime phoneVerifiedAt, String status, long version, boolean created) {}

    /** 手机号核验结果；merged 表示已把当前微信绑定迁至手机号原属会员。 */
    record PhoneVerification(WechatMember member, boolean merged) {}

    /**
     * 按微信绑定查找会员；同一 (appId, openId) 首次登录自动建档并绑定，冻结会员拒绝登录。
     * 并发首次登录通过绑定唯一键收敛为同一会员。
     */
    WechatMember loginByWechat(WechatIdentity identity);

    /**
     * 核验当前微信会话对应会员的手机号。
     * 手机号不属于其他会员时写入当前会员；属于其他会员时按归属规则迁移绑定或拒绝冲突。
     *
     * @param currentUserId 当前令牌所属会员
     * @param appId 当前令牌认证的小程序 AppID
     * @param openId 当前令牌认证的微信 OpenID
     * @param phone 微信核验返回的大陆手机号
     */
    PhoneVerification verifyPhone(long currentUserId, String appId, String openId, String phone);

    /**
     * 当前 (appId, openId) 是否为该会员的有效微信绑定。
     * 用于支付等高风险业务避免会话身份被合并或迁移后继续代付。
     */
    boolean ownsBinding(long userId, String appId, String openId);

    /**
     * 当会员展示名为空，或等于指定可替换默认名时更新为目标名称（不递增会话版本号）。
     *
     * @param userId 目标会员主键
     * @param displayName 写入的新展示名
     * @param replaceableName 允许被替换的默认展示名，可为空
     * @return 是否实际更新了展示名
     */
    boolean updateDisplayNameIfReplaceable(long userId, String displayName, String replaceableName);
}
