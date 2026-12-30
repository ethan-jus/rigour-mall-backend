package com.rigour.mall.integration.sms;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.trade.api.TradeError;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.stream.Stream;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/** 腾讯云短信 SendSms，固定 HTTPS 域名，禁用重定向，不记录号码、报文、授权头或网关错误原文。 */
@Component
@EnableConfigurationProperties(SmsProperties.class)
final class TencentOrderApprovalSms implements OrderApprovalSms, AutoCloseable {
    private static final Logger LOG = LoggerFactory.getLogger(TencentOrderApprovalSms.class);
    private static final String DAILY_LIMIT = "LimitExceeded.PhoneNumberDailyLimit";
    private static final String HOST = "sms.tencentcloudapi.com";
    private static final String HEADERS = "content-type;host;x-tc-action";
    private final SmsProperties props;
    private final ObjectMapper json;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
            .followRedirects(HttpClient.Redirect.NEVER).build();

    TencentOrderApprovalSms(SmsProperties props, ObjectMapper json) {
        this.props = props;
        this.json = json;
    }

    @Override
    public boolean ready() {
        return props.enabled() && Stream.of(props.secretId(), props.secretKey(), props.sdkAppId(), props.templateId(),
                props.signName(), props.region()).allMatch(value -> value != null && !value.isBlank())
                && props.sdkAppId().matches("[0-9]+") && props.templateId().matches("[0-9]+")
                && props.region().matches("[a-z0-9-]+");
    }

    @Override
    public void send(String phone, String challengeNo, String code, Integer validMinutes) {
        if (!ready()) {
            throw new BizException(ErrorCode.ORDER_SMS_UNAVAILABLE, "负责人短信验证暂未开通，请联系管理员");
        }
        byte[] body = requestBody(phone, challengeNo, code, validMinutes);
        var now = Instant.now();
        try {
            var request = HttpRequest.newBuilder(URI.create("https://" + HOST + "/")).timeout(Duration.ofSeconds(5))
                    .header("Content-Type", "application/json").header("X-TC-Action", "SendSms")
                    .header("X-TC-Timestamp", Long.toString(now.getEpochSecond())).header("X-TC-Version", "2021-01-11")
                    .header("X-TC-Region", props.region()).header("Authorization", authorization(now, body))
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body));
            if (props.sessionToken() != null && !props.sessionToken().isBlank()) {
                request.header("X-TC-Token", props.sessionToken());
            }
            var response = client.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                diagnostic("HTTP_" + response.statusCode(), null, null);
                throw failed();
            }
            if (!accepted(response.body(), phone, challengeNo)) throw failed();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            diagnostic("INTERRUPTED", null, null);
            throw failed();
        } catch (IOException | IllegalArgumentException | JacksonException error) {
            diagnostic(error.getClass().getSimpleName(), null, null);
            throw failed();
        }
    }

    byte[] requestBody(String phone, String challengeNo, String code, Integer validMinutes) {
        var payload = json.createObjectNode();
        payload.put("SmsSdkAppId", props.sdkAppId()).put("TemplateId", props.templateId())
                .put("SignName", props.signName()).put("SessionContext", challengeNo);
        payload.putArray("PhoneNumberSet").add("+86" + phone);
        var params = payload.putArray("TemplateParamSet").add(code);
        if (validMinutes != null) params.add(validMinutes.toString());
        return json.writeValueAsBytes(payload);
    }

    boolean accepted(byte[] bytes, String phone, String challengeNo) {
        if (bytes == null || bytes.length == 0) {
            diagnostic("EMPTY_RESPONSE", null, null);
            return false;
        }
        var result = json.readTree(bytes).path("Response");
        var statuses = result.path("SendStatusSet");
        var status = statuses.path(0);
        String requestId = result.path("RequestId").asString("");
        String error = result.path("Error").path("Code").asString("");
        String code = status.path("Code").asString("");
        if (result.has("Error")) {
            diagnostic("API_REJECTED", error, requestId);
            if (DAILY_LIMIT.equals(error) && !result.has("SendStatusSet")) {
                throw TradeError.APPROVAL_SMS_DAILY_LIMIT.exception();
            }
        } else if (!statuses.isArray() || statuses.size() != 1) {
            diagnostic("INVALID_STATUS_COUNT", null, requestId);
        } else if (!"Ok".equals(code)) {
            diagnostic("SMS_REJECTED", code, requestId);
            // 拒收回执可能缺少回显字段。有回显时必须与本次单号码请求相符。
            String recipient = status.path("PhoneNumber").asString("");
            String context = status.path("SessionContext").asString("");
            if (DAILY_LIMIT.equals(code) && (recipient.isEmpty() || recipient.equals("+86" + phone))
                    && (context.isEmpty() || context.equals(challengeNo))) {
                throw TradeError.APPROVAL_SMS_DAILY_LIMIT.exception();
            }
        } else if (!challengeNo.equals(status.path("SessionContext").asString(""))) diagnostic("CONTEXT_MISMATCH", null, requestId);
        else if (!("+86" + phone).equals(status.path("PhoneNumber").asString(""))) diagnostic("RECIPIENT_MISMATCH", null, requestId);
        else if (status.path("SerialNo").asString("").isBlank()) diagnostic("MISSING_SERIAL", null, requestId);
        else return true;
        return false;
    }

    // 只记录本地分类、格式受限的渠道错误码及请求编号。不要输出错误正文、异常消息或任何验证材料。
    private static void diagnostic(String category, String error, String requestId) {
        String safeError = error != null && error.matches("[A-Za-z][A-Za-z.]{0,79}") ? error : "-";
        String safeId = requestId != null && requestId.matches("(?i)[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}")
                ? requestId : "-";
        LOG.warn("负责人短信受理未确认 traceId={} category={} providerCode={} requestId={}",
                MDC.get("orderTraceId"), category, safeError, safeId);
    }

    // https://cloud.tencent.com/document/api/382/52072 ，TC3 的日期和请求秒时间戳必须取同一 UTC 时刻。
    String authorization(Instant now, byte[] body) {
        try {
            String date = now.atZone(ZoneOffset.UTC).toLocalDate().toString();
            String scope = date + "/sms/tc3_request";
            var hex = HexFormat.of();
            var digest = MessageDigest.getInstance("SHA-256");
            String canonical = "POST\n/\n\ncontent-type:application/json\nhost:" + HOST
                    + "\nx-tc-action:sendsms\n\n" + HEADERS + "\n" + hex.formatHex(digest.digest(body));
            String input = "TC3-HMAC-SHA256\n" + now.getEpochSecond() + "\n" + scope + "\n"
                    + hex.formatHex(digest.digest(canonical.getBytes(UTF_8)));
            byte[] dateKey = hmac(("TC3" + props.secretKey()).getBytes(UTF_8), date);
            byte[] key = hmac(hmac(dateKey, "sms"), "tc3_request");
            return "TC3-HMAC-SHA256 Credential=" + props.secretId() + "/" + scope + ", SignedHeaders=" + HEADERS
                    + ", Signature=" + hex.formatHex(hmac(key, input));
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static byte[] hmac(byte[] key, String value) throws GeneralSecurityException {
        var mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(value.getBytes(UTF_8));
    }

    private static BizException failed() {
        return new BizException(ErrorCode.ORDER_SMS_UPSTREAM_FAILURE, "负责人短信发送未确认，请稍后重试");
    }

    @Override
    public void close() {
        client.close();
    }
}
