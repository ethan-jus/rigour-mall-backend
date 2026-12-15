package com.rigour.mall.identity.api;

import java.time.LocalDateTime;

/**
 * 小程序订单使用的有效会员身份，不包含会话令牌。
 *
 * @param userId 会员主键，来源为服务端认证。
 * @param userNo 会员业务编号，取自已认证的会员主档，用于订单关联。
 * @param verifiedPhone 会员已核验手机号，无记录时为空。
 * @param phoneVerifiedAt 最近手机号核验时间，按 UTC 保存，旧会员记录可能为空。
 * @param version 会员档案版本，用于识别当前会话及资料变动。
 */
public record CheckoutBuyer(long userId, String userNo, String verifiedPhone, LocalDateTime phoneVerifiedAt, long version) {
    @Override
    public String toString() {
        return "CheckoutBuyer[userId=" + userId + ", version=" + version + "]";
    }
}
