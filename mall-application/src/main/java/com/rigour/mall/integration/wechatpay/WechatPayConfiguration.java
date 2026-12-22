package com.rigour.mall.integration.wechatpay;

import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 注册微信渠道配置属性，并在启用支付时做启动级一致性校验。 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({WechatMiniProperties.class, WechatPayProperties.class})
class WechatPayConfiguration {

    @Bean
    ApplicationRunner validateWechatProperties(WechatMiniProperties mini, WechatPayProperties pay) {
        return args -> validate(mini, pay);
    }

    /** 未启用支付时不阻塞启动；启用时任何缺失或不一致都立即失败，避免半配置运行。 */
    static void validate(WechatMiniProperties mini, WechatPayProperties pay) {
        if (pay == null || !pay.enabled()) {
            return;
        }
        if (!pay.ready()) {
            throw new IllegalStateException("微信支付已启用但配置不完整或无效，请检查商户号、证书、公钥及回调地址");
        }
        if (mini == null || !mini.ready()) {
            throw new IllegalStateException("微信支付已启用但小程序 AppID 或 AppSecret 未配置");
        }
        if (!pay.appId().equals(mini.appId())) {
            throw new IllegalStateException("微信支付 AppID 必须与小程序 AppID 一致");
        }
    }
}
