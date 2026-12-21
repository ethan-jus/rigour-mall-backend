package com.rigour.mall.usecase.trade.checkout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.integration.sms.OrderApprovalSms;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

class ApprovalChannelTest {
    private final OrderApprovalSms sms = mock(OrderApprovalSms.class);
    private final Instant now = Instant.parse("2026-12-31T15:58:12Z");

    @Test
    void wholeMinutesCannotOutliveQuoteMidnightOrSmsLimit() {
        var channel = new ApprovalChannel(sms, "6", "CODE_MINUTES");
        var midnight = QuoteTickets.expiresAt(now, now, true);
        assertThat(channel.validity(now, midnight)).isEqualTo(new ApprovalChannel.Validity(now.plusSeconds(60), 1));
        assertThat(channel.validity(now, now.plusSeconds(600))).isEqualTo(new ApprovalChannel.Validity(now.plusSeconds(600), 10));
        assertThat(channel.validity(now, now.plusSeconds(3600))).isEqualTo(new ApprovalChannel.Validity(now.plusSeconds(1800), 30));
        assertThatThrownBy(() -> channel.validity(now, now.plusMillis(59999)))
                .isInstanceOf(BizException.class).hasMessageContaining("重新预结算");
    }

    @Test
    void smsMinutesAreFlooredAtTheInstantOfSending() {
        var channel = new ApprovalChannel(sms, "6", "CODE_MINUTES");
        Instant expiry = now.plusSeconds(500);
        assertThat(channel.validity(now, expiry).minutes()).isEqualTo(8);
        assertThat(channel.validity(now.plusSeconds(20), expiry).minutes()).isEqualTo(8);
        assertThat(channel.validity(now.plusSeconds(20).plusMillis(1), expiry).minutes()).isEqualTo(7);
    }

    @Test
    void readsComposeVariablesForLegacyModeAndLength() {
        when(sms.ready()).thenReturn(true);
        new ApplicationContextRunner().withBean(OrderApprovalSms.class, () -> sms)
                .withBean(ApprovalChannel.class)
                .withInitializer(context -> {
                    var env = context.getEnvironment();
                    String name = StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME;
                    env.getPropertySources().replace(name, new SystemEnvironmentPropertySource(name,
                            Map.of("MALL_SMS_TEMPLATEPARAMS", "CODE", "MALL_SMS_CODELENGTH", "4")));
                    ConfigurationPropertySources.attach(env);
                }).run(context -> {
                    var channel = context.getBean(ApprovalChannel.class);
                    assertThat(channel.codeLength()).isEqualTo(4);
                    assertThat(channel.validity(now, now.plusSeconds(59)).minutes()).isNull();
                });
    }

    @Test
    void legacyTemplatePreservesOriginalExpiryAndInvalidSettingsDisableSending() {
        when(sms.ready()).thenReturn(true);
        var channel = new ApprovalChannel(sms, "4", "CODE");
        assertThat(channel.ready()).isTrue();
        assertThat(channel.validity(now, now.plusSeconds(59))).isEqualTo(new ApprovalChannel.Validity(now.plusSeconds(59), null));
        assertThatThrownBy(() -> channel.validity(now, now)).isInstanceOf(BizException.class);
        assertThat(new ApprovalChannel(sms, "6", "UNKNOWN").ready()).isFalse();
        assertThat(new ApprovalChannel(sms, "7", "CODE_MINUTES").ready()).isFalse();
    }
}
