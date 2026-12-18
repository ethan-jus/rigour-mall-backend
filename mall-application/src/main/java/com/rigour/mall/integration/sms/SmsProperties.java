package com.rigour.mall.integration.sms;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** 独立短信通道，默认关闭，禁止回退到对象存储密钥或演示验证码。 */
@ConfigurationProperties("mall.sms")
record SmsProperties(@DefaultValue("false") boolean enabled, String secretId, String secretKey,
                     String sdkAppId, String templateId, String signName,
                     @DefaultValue("ap-guangzhou") String region, String sessionToken) {
    @Override
    public String toString() {
        return "SmsProperties[enabled=" + enabled + "]";
    }
}
