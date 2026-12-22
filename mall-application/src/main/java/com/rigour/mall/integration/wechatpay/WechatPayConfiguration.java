package com.rigour.mall.integration.wechatpay;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/** 注册微信渠道配置属性，并在启用支付时做启动级一致性校验。 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({WechatMiniProperties.class, WechatPayProperties.class})
class WechatPayConfiguration {
    private static final Logger LOG = LoggerFactory.getLogger(WechatPayConfiguration.class);

    @Bean
    ApplicationRunner validateWechatProperties(
            WechatMiniProperties mini, WechatPayProperties pay, Environment environment) {
        return args -> {
            validate(mini, pay);
            if (pay != null && pay.enabled()
                    && !environment.getProperty("mall.finance.refund.cancellation.enabled", Boolean.class, false)) {
                LOG.warn("微信支付已启用但已付撤销开关关闭，已付未发货订单暂不能由会员撤销退款，"
                        + "联调与上线需设置 MALL_FINANCE_REFUND_CANCELLATION_ENABLED=true");
            }
        };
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
