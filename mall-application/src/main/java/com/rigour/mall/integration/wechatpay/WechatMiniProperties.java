package com.rigour.mall.integration.wechatpay;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** 小程序登录与手机号快速验证所需的应用凭证，默认未配置，不记录密钥。 */
@ConfigurationProperties("mall.wechat.mini")
public record WechatMiniProperties(
        String appId,
        String appSecret,
        @DefaultValue("https://api.weixin.qq.com") String baseUrl,
        @DefaultValue("5") int connectTimeoutSeconds,
        @DefaultValue("10") int requestTimeoutSeconds) {

    public boolean ready() {
        return notBlank(appId)
                && notBlank(appSecret)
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
        return "WechatMiniProperties[appId=" + (notBlank(appId) ? appId : "未配置") + "]";
    }
}
