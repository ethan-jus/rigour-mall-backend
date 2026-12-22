package com.rigour.mall.integration.wechatpay;

import java.nio.charset.StandardCharsets;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** 微信支付直连商户配置。凭证未就绪时保持关闭，应用可正常启动，业务接口返回未开通错误。 */
@ConfigurationProperties("mall.wechat.pay")
public record WechatPayProperties(
        @DefaultValue("false") boolean enabled,
        String appId,
        String mchId,
        String apiV3Key,
        String merchantSerialNo,
        String privateKey,
        String platformPublicKey,
        String platformPublicKeySerial,
        String notifyUrl,
        String refundNotifyUrl,
        @DefaultValue("https://api.mch.weixin.qq.com") String baseUrl,
        @DefaultValue("5") int connectTimeoutSeconds,
        @DefaultValue("10") int requestTimeoutSeconds) {

    /** 仅支持微信支付公钥模式，公钥 ID 固定以该前缀开头。 */
    static final String PUBLIC_KEY_SERIAL_PREFIX = "PUB_KEY_ID_";

    public boolean ready() {
        return enabled
                && notBlank(appId)
                && notBlank(mchId)
                && notBlank(apiV3Key)
                && apiV3Key.getBytes(StandardCharsets.UTF_8).length == 32
                && notBlank(merchantSerialNo)
                && notBlank(privateKey)
                && notBlank(platformPublicKey)
                && notBlank(platformPublicKeySerial)
                && platformPublicKeySerial.startsWith(PUBLIC_KEY_SERIAL_PREFIX)
                && WechatUrls.validNotifyUrl(notifyUrl)
                && WechatUrls.validNotifyUrl(refundNotifyUrl)
                && WechatUrls.validBaseUrl(baseUrl, true)
                && connectTimeoutSeconds > 0
                && requestTimeoutSeconds > 0;
    }

    public String normalizedBaseUrl() {
        return WechatUrls.normalizeBaseUrl(baseUrl);
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }

    @Override
    public String toString() {
        return "WechatPayProperties[enabled=" + enabled + ", mchId=" + (notBlank(mchId) ? mchId : "未配置") + "]";
    }
}
