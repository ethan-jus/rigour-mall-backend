package com.rigour.mall.integration.sms;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.trade.api.TradeError;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

/** 不连接外部短信服务。验签向量和回执均为独立生成的测试数据。 */
class TencentOrderApprovalSmsTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void disabledOrIncompleteConfigurationNeverMakesRequest() {
        for (boolean enabled : new boolean[] {false, true}) {
            var props = new SmsProperties(enabled, null, null, null, null, null, null, null);
            try (var sms = new TencentOrderApprovalSms(props, json)) {
                assertThat(sms.ready()).isFalse();
                assertThatThrownBy(() -> sms.send("", "", "", 5)).isInstanceOf(BizException.class)
                        .hasMessageContaining("暂未开通");
            }
        }
    }

    @Test
    void sendsCodeThenWholeMinutesAsStringsAndSupportsCodeOnlyTemplate() {
        var config = new SmsProperties(true, "test", "synthetic-testing", "1", "2", "测试", "ap-guangzhou", null);
        try (var sms = new TencentOrderApprovalSms(config, json)) {
            String code = "0" + java.util.concurrent.ThreadLocalRandom.current().nextInt(10000, 100000);
            var request = json.readTree(sms.requestBody("13800000091", "challenge", code, 8));
            assertThat(request.path("TemplateParamSet")).isEqualTo(json.createArrayNode().add(code).add("8"));
            assertThat(request.path("PhoneNumberSet")).isEqualTo(json.createArrayNode().add("+8613800000091"));
            assertThat(request.path("SessionContext").asString()).isEqualTo("challenge");
            var legacy = json.readTree(sms.requestBody("13800000091", "challenge", code, null));
            assertThat(legacy.path("TemplateParamSet")).isEqualTo(json.createArrayNode().add(code));
        }
    }

    @Test
    void onlyExplicitDailyLimitForThisRequestReportsNoSend() {
        var config = new SmsProperties(true, "test", "synthetic-testing", "1", "2", "测试", "ap-guangzhou", null);
        try (var sms = new TencentOrderApprovalSms(config, json)) {
            String apiError = """
                    {"Response":{"Error":{"Code":"LimitExceeded.PhoneNumberDailyLimit"}}}
                    """;
            String rejection = """
                    {"Response":{"SendStatusSet":[{"Code":"LimitExceeded.PhoneNumberDailyLimit",
                    "PhoneNumber":"+8613800000091","SessionContext":"challenge"}]}}
                    """;
            for (String response : new String[]{apiError, rejection}) {
                assertThatThrownBy(() -> sms.accepted(response.getBytes(UTF_8), "13800000091", "challenge"))
                        .isInstanceOfSatisfying(BizException.class, e -> {
                            assertThat(e.errorCode()).isEqualTo(ErrorCode.ORDER_SMS_UPSTREAM_FAILURE);
                            assertThat(e.reason()).isEqualTo(TradeError.APPROVAL_SMS_DAILY_LIMIT);
                            assertThat(e.getMessage()).contains("今日短信发送上限", "本次未发送")
                                    .doesNotContain("稍后重试", "13800000091", "challenge");
                        });
            }
            assertThat(sms.accepted(rejection.getBytes(UTF_8), "13800000092", "challenge")).isFalse();
            assertThat(sms.accepted(rejection.getBytes(UTF_8), "13800000091", "other")).isFalse();
            String hourly = rejection.replace("PhoneNumberDailyLimit", "PhoneNumberOneHourLimit");
            assertThat(sms.accepted(hourly.getBytes(UTF_8), "13800000091", "challenge")).isFalse();
            String multiple = rejection.replace("]}", ",{}]}");
            assertThat(sms.accepted(multiple.getBytes(UTF_8), "13800000091", "challenge")).isFalse();
        }
    }

    @Test
    void usesUtcSignatureAndChecksSingleRecipientAndChallengeOnSuccess() {
        var config = new SmsProperties(true, "test", "synthetic-testing", "1", "2", "测试", "ap-guangzhou", null);
        assertThat(config.toString()).doesNotContain(config.secretKey());
        try (var sms = new TencentOrderApprovalSms(config, json)) {
            assertThat(sms.ready()).isTrue();
            assertThat(sms.authorization(Instant.parse("2024-01-01T00:00:00Z"), "{}".getBytes(UTF_8)))
                    .endsWith("Signature=cc22cd22437ed1665da67cfcc4ab5d95c02728965336cc956b2d3e05c0961339");
            String response = """
                    {"Response":{"SendStatusSet":[{"PhoneNumber":"+8613800000091","SerialNo":"test",
                    "Code":"Ok","SessionContext":"challenge"}]}}
                    """;
            assertThat(sms.accepted(response.getBytes(UTF_8), "13800000091", "challenge")).isTrue();
            assertThat(sms.accepted(response.getBytes(UTF_8), "13800000092", "challenge")).isFalse();
            assertThat(sms.accepted(response.getBytes(UTF_8), "13800000091", "other")).isFalse();
            assertThat(sms.accepted(response.replace("Ok", "Failed").getBytes(UTF_8), "13800000091", "challenge")).isFalse();
            assertThat(sms.accepted("{}".getBytes(UTF_8), "13800000091", "challenge")).isFalse();
        }
    }
}
