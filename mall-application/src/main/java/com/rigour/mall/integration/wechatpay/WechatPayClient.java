package com.rigour.mall.integration.wechatpay;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.HexFormat;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 微信支付 APIv3 直连商户客户端：请求加签、平台验签、JSAPI 下单、按商户单号查单与关单。
 * 外部调用均不处于数据库事务内；不记录密钥、完整报文或敏感请求头。
 */
@Component
public class WechatPayClient {
    private static final Logger LOG = LoggerFactory.getLogger(WechatPayClient.class);
    private static final Pattern TXN_NO = Pattern.compile("ZF[1-9][0-9]{0,18}");
    private static final Pattern OPEN_ID = Pattern.compile("[A-Za-z0-9_-]{1,128}");
    private static final Pattern PREPAY_ID = Pattern.compile("[A-Za-z0-9_-]{1,128}");
    private static final Pattern TRANSACTION_ID = Pattern.compile("[A-Za-z0-9_-]{1,128}");
    private static final Pattern REFUND_NO = Pattern.compile("TK[1-9][0-9]{0,18}");
    private static final Pattern REFUND_ID = Pattern.compile("[A-Za-z0-9_-]{1,128}");
    private static final Pattern REFUND_STATUS = Pattern.compile("SUCCESS|PROCESSING|CLOSED|ABNORMAL");
    private static final Pattern TRADE_STATE = Pattern.compile("[A-Z_]{1,32}");
    private static final Pattern ERROR_CODE = Pattern.compile("[A-Za-z0-9_]{1,64}");
    private static final DateTimeFormatter EXPIRE_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX").withZone(ZoneOffset.ofHours(8));
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final long SIGNATURE_TOLERANCE_SECONDS = 300;

    private final WechatPayProperties props;
    private final ObjectMapper json;
    private final Clock clock;
    private final HttpClient client;
    private volatile WechatPayCrypto crypto;

    @Autowired
    WechatPayClient(WechatPayProperties props, ObjectMapper json) {
        this(props, json, Clock.systemUTC());
    }

    WechatPayClient(WechatPayProperties props, ObjectMapper json, Clock clock) {
        this.props = props;
        this.json = json;
        this.clock = clock;
        this.client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(Math.max(1, props.connectTimeoutSeconds())))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    /** JSAPI 下单入参；金额为人民币分，截止时间为 UTC 时刻。 */
    public record JsapiOrder(String outTradeNo, String description, long amountFen, Instant expireAt, String openId) {}

    /** 小程序 wx.requestPayment 调起参数。 */
    public record JsapiPay(String appId, String timeStamp, String nonceStr, String packageValue,
                           String signType, String paySign) {}

    /** 查单结果；time_expire 等字段由调用方按业务需要核对。 */
    public record PaymentStatus(String tradeState, String transactionId, Instant successTime,
                                Integer totalFen, String currency) {}

    /** 申请退款入参；金额为人民币分，outTradeNo 为原支付商户单号，outRefundNo 为原退款单号。 */
    public record RefundOrder(String outTradeNo, String outRefundNo, long refundFen, long totalFen) {}

    /** 退款申请受理结果；仅代表渠道已受理，最终结果由查单或回调确认。 */
    public record RefundSubmit(String refundId, String status) {}

    /** 退款查单结果；status 为 NOT_EXIST 表示渠道确认从未受理。 */
    public record RefundStatus(String status, String refundId, Instant successTime,
                               RefundOrder evidence, String transactionId) {}

    /** JSAPI 下单并生成小程序调起参数。 */
    public JsapiPay prepay(JsapiOrder order) {
        requireReady();
        if (order == null || order.outTradeNo() == null || !TXN_NO.matcher(order.outTradeNo()).matches()
                || order.description() == null || order.description().isBlank()
                || order.amountFen() <= 0 || order.expireAt() == null
                || order.openId() == null || !OPEN_ID.matcher(order.openId()).matches()) {
            throw new IllegalArgumentException("微信支付下单参数无效");
        }
        String description = truncate(order.description().strip(), 127);
        var body = json.createObjectNode();
        body.put("appid", props.appId());
        body.put("mchid", props.mchId());
        body.put("description", description);
        body.put("out_trade_no", order.outTradeNo());
        body.put("time_expire", EXPIRE_FORMAT.format(order.expireAt()));
        body.put("notify_url", props.notifyUrl());
        var amount = body.putObject("amount");
        amount.put("total", order.amountFen());
        amount.put("currency", "CNY");
        body.putObject("payer").put("openid", order.openId());

        HttpResponse<byte[]> response = send("POST", "/v3/pay/transactions/jsapi", body);
        if (response.statusCode() != 200) {
            throw failure(response);
        }
        String prepayId = text(parseJson(response.body()), "prepay_id");
        if (prepayId == null || !PREPAY_ID.matcher(prepayId).matches()) {
            LOG.warn("微信支付下单响应缺少有效 prepay_id");
            throw WechatPayException.unknown("INVALID_RESPONSE", "微信支付下单响应无效");
        }
        String timeStamp = Long.toString(clock.instant().getEpochSecond());
        String nonceStr = nonce();
        String packageValue = "prepay_id=" + prepayId;
        String message = props.appId() + "\n" + timeStamp + "\n" + nonceStr + "\n" + packageValue + "\n";
        return new JsapiPay(props.appId(), timeStamp, nonceStr, packageValue, "RSA",
                crypto().signMerchant(message));
    }

    /** 按商户支付单号查询。微信返回 ORDER_NOT_EXIST 时以 NOT_EXIST 状态表示。 */
    public PaymentStatus query(String outTradeNo) {
        requireReady();
        requireTxnNo(outTradeNo);
        String path = "/v3/pay/transactions/out-trade-no/" + outTradeNo + "?mchid=" + encode(props.mchId());
        HttpResponse<byte[]> response = send("GET", path, null);
        if (response.statusCode() == 200) {
            return parsePayment(response.body(), outTradeNo);
        }
        String code = errorCode(response.body());
        if (response.statusCode() == 404 && "ORDER_NOT_EXIST".equals(code)) {
            return new PaymentStatus("NOT_EXIST", null, null, null, null);
        }
        throw failure(response);
    }

    /** 按商户支付单号关单；成功返回后仍需查单确认关闭状态。 */
    public void close(String outTradeNo) {
        requireReady();
        requireTxnNo(outTradeNo);
        var body = json.createObjectNode().put("mchid", props.mchId());
        HttpResponse<byte[]> response = send("POST", "/v3/pay/transactions/out-trade-no/" + outTradeNo + "/close", body);
        if (response.statusCode() == 204 || response.statusCode() == 200) {
            return;
        }
        throw failure(response);
    }

    /** 申请原路退款；以原商户退款单号幂等，同一单号重复请求不会再次出款。 */
    public RefundSubmit refund(RefundOrder order) {
        requireReady();
        if (order == null || order.outTradeNo() == null || !TXN_NO.matcher(order.outTradeNo()).matches()
                || order.outRefundNo() == null || !REFUND_NO.matcher(order.outRefundNo()).matches()
                || order.refundFen() <= 0 || order.totalFen() <= 0 || order.refundFen() > order.totalFen()) {
            throw new IllegalArgumentException("微信支付退款参数无效");
        }
        var body = json.createObjectNode();
        body.put("out_trade_no", order.outTradeNo());
        body.put("out_refund_no", order.outRefundNo());
        body.put("notify_url", props.refundNotifyUrl());
        var amount = body.putObject("amount");
        amount.put("refund", order.refundFen());
        amount.put("total", order.totalFen());
        amount.put("currency", "CNY");
        HttpResponse<byte[]> response = send("POST", "/v3/refund/domestic/refunds", body);
        if (response.statusCode() != 200) {
            throw failure(response);
        }
        JsonNode root = parseJson(response.body());
        String refundId = text(root, "refund_id");
        if (refundId == null || !REFUND_ID.matcher(refundId).matches()) {
            LOG.warn("微信支付退款响应缺少有效 refund_id");
            throw WechatPayException.unknown("INVALID_RESPONSE", "微信支付退款响应无效");
        }
        String echoed = text(root, "out_refund_no");
        if (!order.outRefundNo().equals(echoed)
                || (root.has("out_trade_no") && !order.outTradeNo().equals(text(root, "out_trade_no")))
                || (root.has("amount") && !order.equals(refundEvidence(root, order.outRefundNo())))) {
            LOG.warn("微信支付退款响应退款单号不一致");
            throw WechatPayException.unknown("INVALID_RESPONSE", "微信支付退款响应无效");
        }
        String status = text(root, "status");
        if (status != null && !REFUND_STATUS.matcher(status).matches()) {
            LOG.warn("微信支付退款响应状态无效");
            throw WechatPayException.unknown("INVALID_RESPONSE", "微信支付退款响应无效");
        }
        return new RefundSubmit(refundId, status);
    }

    /** 按商户退款单号查询；404 且 RESOURCE_NOT_EXISTS 时以 NOT_EXIST 状态表示，其余失败均按未知处理。 */
    public RefundStatus queryRefund(String outRefundNo) {
        requireReady();
        if (outRefundNo == null || !REFUND_NO.matcher(outRefundNo).matches()) {
            throw new IllegalArgumentException("微信支付退款单号无效");
        }
        HttpResponse<byte[]> response = send("GET", "/v3/refund/domestic/refunds/" + outRefundNo, null);
        if (response.statusCode() == 200) {
            JsonNode root = parseJson(response.body());
            String status = text(root, "status");
            if (status == null || !REFUND_STATUS.matcher(status).matches()) {
                LOG.warn("微信支付退款查单响应缺少有效状态");
                throw WechatPayException.unknown("INVALID_RESPONSE", "微信支付退款查单响应无效");
            }
            RefundOrder evidence = refundEvidence(root, outRefundNo);
            String transactionId = text(root, "transaction_id");
            if (root.has("transaction_id") && (transactionId == null || !TRANSACTION_ID.matcher(transactionId).matches())) {
                throw WechatPayException.unknown("INVALID_RESPONSE", "微信退款查单的原支付凭证无效");
            }
            String refundId = text(root, "refund_id");
            if (refundId == null || !REFUND_ID.matcher(refundId).matches()) {
                LOG.warn("微信支付退款查单响应 refund_id 无效");
                throw WechatPayException.unknown("INVALID_RESPONSE", "微信支付退款查单响应无效");
            }
            Instant successTime = null;
            String success = text(root, "success_time");
            if (success != null && !success.isBlank()) {
                try {
                    successTime = OffsetDateTime.parse(success).toInstant();
                } catch (DateTimeParseException invalid) {
                    LOG.warn("微信支付退款查单响应 success_time 无效");
                    throw WechatPayException.unknown("INVALID_RESPONSE", "微信支付退款查单响应无效");
                }
            }
            return new RefundStatus(status, refundId, successTime, evidence, transactionId);
        }
        String code = errorCode(response.body());
        if (response.statusCode() == 404 && code != null && WechatPayErrors.REFUND_NOT_EXISTS.contains(code)) {
            return new RefundStatus("NOT_EXIST", null, null, null, null);
        }
        if (response.statusCode() == 404) {
            LOG.warn("微信支付退款查单返回无法识别的 404");
            throw WechatPayException.unknown(code != null ? code : "HTTP_404", "微信支付退款查单响应无效");
        }
        WechatPayException error = failure(response);
        if (error.kind() == WechatPayException.Kind.REJECTED) {
            throw WechatPayException.unknown(error.upstreamCode() != null ? error.upstreamCode()
                    : "HTTP_" + response.statusCode(), "微信支付退款查单失败");
        }
        throw error;
    }

    private void requireReady() {
        if (!props.ready()) {
            throw WechatPayException.disabled();
        }
    }

    private static void requireTxnNo(String outTradeNo) {
        if (outTradeNo == null || !TXN_NO.matcher(outTradeNo).matches()) {
            throw new IllegalArgumentException("微信支付商户单号无效");
        }
    }

    /** 发送已加签请求并校验响应签名；2xx 必须验签通过（204 空响应允许无签名头）。 */
    private HttpResponse<byte[]> send(String method, String path, JsonNode payload) {
        WechatPayCrypto signer = crypto();
        String body = payload == null ? "" : writeJson(payload);
        String timestamp = Long.toString(clock.instant().getEpochSecond());
        String nonce = nonce();
        String message = method + "\n" + path + "\n" + timestamp + "\n" + nonce + "\n" + body + "\n";
        String authorization = "WECHATPAY2-SHA256-RSA2048 mchid=\"" + props.mchId() + "\",nonce_str=\"" + nonce
                + "\",timestamp=\"" + timestamp + "\",serial_no=\"" + props.merchantSerialNo()
                + "\",signature=\"" + signer.signMerchant(message) + "\"";
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(props.normalizedBaseUrl() + path))
                .timeout(Duration.ofSeconds(Math.max(1, props.requestTimeoutSeconds())))
                .header("Authorization", authorization)
                .header("Accept", "application/json")
                .header("User-Agent", "rigour-mall-wechatpay/1.0");
        if (payload == null) {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            builder.header("Content-Type", "application/json");
            builder.method(method, HttpRequest.BodyPublishers.ofString(body, UTF_8));
        }
        HttpResponse<byte[]> response;
        try {
            response = client.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw WechatPayException.unknown("INTERRUPTED", "微信支付请求被中断");
        } catch (IOException io) {
            throw WechatPayException.unknown("NETWORK_ERROR", "微信支付请求结果未知");
        }
        verifyResponse(response);
        return response;
    }

    private void verifyResponse(HttpResponse<byte[]> response) {
        int status = response.statusCode();
        String serial = response.headers().firstValue("Wechatpay-Serial").orElse(null);
        String timestamp = response.headers().firstValue("Wechatpay-Timestamp").orElse(null);
        String nonce = response.headers().firstValue("Wechatpay-Nonce").orElse(null);
        String signature = response.headers().firstValue("Wechatpay-Signature").orElse(null);
        boolean complete = serial != null && timestamp != null && nonce != null && signature != null;
        boolean anyPresent = serial != null || timestamp != null || nonce != null || signature != null;
        boolean success = status >= 200 && status < 300;
        if (!complete && success && status == 204 && !anyPresent) {
            return;
        }
        if (!complete) {
            LOG.error("微信支付响应签名头不完整，状态={}", status);
            throw WechatPayException.unknown("RESPONSE_SIGNATURE_INVALID", "微信支付响应验签失败");
        }
        if (!props.platformPublicKeySerial().equals(serial)) {
            LOG.error("微信支付响应平台公钥序列号不匹配，状态={}", status);
            throw WechatPayException.unknown("RESPONSE_SIGNATURE_INVALID", "微信支付响应验签失败");
        }
        long ts;
        try {
            ts = Long.parseLong(timestamp);
        } catch (NumberFormatException invalid) {
            throw WechatPayException.unknown("RESPONSE_TIMESTAMP_INVALID", "微信支付响应验签失败");
        }
        if (Math.abs(clock.instant().getEpochSecond() - ts) > SIGNATURE_TOLERANCE_SECONDS) {
            LOG.error("微信支付响应时间戳超出允许范围，状态={}", status);
            throw WechatPayException.unknown("RESPONSE_TIMESTAMP_INVALID", "微信支付响应验签失败");
        }
        String message = timestamp + "\n" + nonce + "\n" + new String(response.body(), UTF_8) + "\n";
        if (!crypto().verifyPlatform(message, signature)) {
            LOG.error("微信支付响应验签失败，状态={}", status);
            throw WechatPayException.unknown("RESPONSE_SIGNATURE_INVALID", "微信支付响应验签失败");
        }
    }

    private WechatPayException failure(HttpResponse<byte[]> response) {
        int status = response.statusCode();
        String code = errorCode(response.body());
        if (status >= 500) {
            return WechatPayException.unknown(code != null ? code : "HTTP_" + status, "微信支付服务暂不可用");
        }
        if (status == 429) {
            return WechatPayException.unknown(code != null ? code : "HTTP_429", "微信支付请求过于频繁");
        }
        if (status == 401 || status == 403) {
            return WechatPayException.unknown(code != null ? code : "HTTP_" + status, "微信支付鉴权失败");
        }
        if (status >= 400 && code != null) {
            return WechatPayException.rejected(code);
        }
        return WechatPayException.unknown(code != null ? code : "HTTP_" + status, "微信支付请求结果未知");
    }

    /** 仅采信渠道响应中的原始编号、币种及整数分，不用本地请求补齐缺失的凭据。 */
    private RefundOrder refundEvidence(JsonNode root, String outRefundNo) {
        String payment = text(root, "out_trade_no");
        String echoed = text(root, "out_refund_no");
        JsonNode amount = root.path("amount");
        JsonNode total = amount.path("total");
        JsonNode refund = amount.path("refund");
        if (!outRefundNo.equals(echoed) || payment == null || !TXN_NO.matcher(payment).matches()
                || (root.has("mchid") && !props.mchId().equals(text(root, "mchid")))
                || (root.has("appid") && !props.appId().equals(text(root, "appid")))
                || !"CNY".equals(text(amount, "currency"))
                || !total.isIntegralNumber() || !total.canConvertToLong()
                || !refund.isIntegralNumber() || !refund.canConvertToLong()
                || refund.asLong() <= 0 || total.asLong() < refund.asLong()) {
            throw WechatPayException.unknown("INVALID_RESPONSE", "微信退款单据、金额或币种无法核对");
        }
        return new RefundOrder(payment, echoed, refund.asLong(), total.asLong());
    }

    private PaymentStatus parsePayment(byte[] body, String outTradeNo) {
        JsonNode root = parseJson(body);
        if (!outTradeNo.equals(text(root, "out_trade_no")) || !props.mchId().equals(text(root, "mchid"))
                || !props.appId().equals(text(root, "appid"))) {
            throw WechatPayException.unknown("INVALID_RESPONSE", "微信支付查单返回的支付单号、商户或应用不符");
        }
        String state = text(root, "trade_state");
        if (state == null || !TRADE_STATE.matcher(state).matches()) {
            LOG.warn("微信支付查单响应缺少有效 trade_state");
            throw WechatPayException.unknown("INVALID_RESPONSE", "微信支付查单响应无效");
        }
        String transactionId = text(root, "transaction_id");
        if (transactionId != null && !TRANSACTION_ID.matcher(transactionId).matches()) {
            LOG.warn("微信支付查单响应 transaction_id 无效");
            throw WechatPayException.unknown("INVALID_RESPONSE", "微信支付查单响应无效");
        }
        Instant successTime = null;
        String success = text(root, "success_time");
        if (success != null) {
            try {
                successTime = OffsetDateTime.parse(success).toInstant();
            } catch (DateTimeParseException invalid) {
                LOG.warn("微信支付查单响应 success_time 无效");
                throw WechatPayException.unknown("INVALID_RESPONSE", "微信支付查单响应无效");
            }
        }
        JsonNode amount = root.path("amount");
        Integer total = null;
        String currency = text(amount, "currency");
        if ("SUCCESS".equals(state) || root.has("amount")) {
            JsonNode value = amount.path("total");
            if (!value.isIntegralNumber() || !value.canConvertToInt() || value.asInt() <= 0 || !"CNY".equals(currency)) {
                throw WechatPayException.unknown("INVALID_RESPONSE", "微信支付查单金额或币种无效");
            }
            total = value.asInt();
        }
        return new PaymentStatus(state, transactionId, successTime, total, currency);
    }

    private String errorCode(byte[] body) {
        try {
            String code = text(parseJson(body), "code");
            return code != null && ERROR_CODE.matcher(code).matches() ? code : null;
        } catch (WechatPayException ignored) {
            return null;
        }
    }

    private JsonNode parseJson(byte[] body) {
        try {
            JsonNode node = json.readTree(body);
            if (node == null || !node.isObject()) {
                throw WechatPayException.unknown("INVALID_RESPONSE", "微信支付响应格式无效");
            }
            return node;
        } catch (JacksonException error) {
            throw WechatPayException.unknown("INVALID_RESPONSE", "微信支付响应格式无效");
        }
    }

    private String writeJson(JsonNode payload) {
        try {
            return json.writeValueAsString(payload);
        } catch (JacksonException error) {
            throw new IllegalStateException("微信支付请求序列化失败", error);
        }
    }

    private WechatPayCrypto crypto() {
        WechatPayCrypto current = crypto;
        if (current == null) {
            synchronized (this) {
                current = crypto;
                if (current == null) {
                    try {
                        current = WechatPayCrypto.from(props);
                    } catch (IllegalStateException invalid) {
                        LOG.error("微信支付密钥或证书配置无效");
                        throw WechatPayException.unknown("CONFIG_INVALID", "微信支付配置无效");
                    }
                    crypto = current;
                }
            }
        }
        return current;
    }

    private static String nonce() {
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    private static String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, UTF_8);
    }

    private static String truncate(String value, int maxCodePoints) {
        if (value.codePointCount(0, value.length()) <= maxCodePoints) {
            return value;
        }
        return value.substring(0, value.offsetByCodePoints(0, maxCodePoints));
    }

    private static String text(JsonNode node, String field) {
        if (node == null || !node.has(field) || !node.get(field).isString()) {
            return null;
        }
        String value = node.get(field).asText();
        return value == null || value.isBlank() ? null : value;
    }
}
