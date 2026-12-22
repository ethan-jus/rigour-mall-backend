package com.rigour.mall.integration.wechatpay;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 微信小程序服务端接口：登录换取 openid，后续手机号快速验证复用同一客户端。 */
@Component
public class MiniProgramClient {
    private static final Logger LOG = LoggerFactory.getLogger(MiniProgramClient.class);
    private static final String OPEN_ID = "[A-Za-z0-9_-]{1,128}";

    private final WechatMiniProperties props;
    private final ObjectMapper json;
    private final HttpClient client;

    MiniProgramClient(WechatMiniProperties props, ObjectMapper json) {
        this.props = props;
        this.json = json;
        this.client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(Math.max(1, props.connectTimeoutSeconds())))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    /** 经 jscode2session 核验得到的小程序身份；session_key 不落库也不记录。 */
    public record LoginIdentity(String openId, String unionId) {}

    public LoginIdentity jscode2session(String code) {
        if (!props.ready()) {
            throw WechatMiniException.disabled();
        }
        String url = props.normalizedBaseUrl() + "/sns/jscode2session?appid=" + encode(props.appId())
                + "&secret=" + encode(props.appSecret()) + "&js_code=" + encode(code)
                + "&grant_type=authorization_code";
        JsonNode body = get(url);
        int errcode = intValue(body, "errcode");
        if (errcode != 0) {
            String upstream = Integer.toString(errcode);
            LOG.warn("微信小程序登录接口返回错误，errcode={}", upstream);
            if (errcode == 40029 || errcode == 40163 || errcode == 41008) {
                throw WechatMiniException.invalidCode(upstream);
            }
            throw WechatMiniException.unavailable(upstream, null);
        }
        String openId = text(body, "openid");
        if (openId == null || !openId.matches(OPEN_ID)) {
            LOG.warn("微信小程序登录接口响应缺少有效 openid");
            throw WechatMiniException.unavailable("INVALID_RESPONSE", null);
        }
        String unionId = text(body, "unionid");
        if (unionId != null && !unionId.matches("[A-Za-z0-9_-]{1,128}")) {
            unionId = null;
        }
        return new LoginIdentity(openId, unionId);
    }

    private JsonNode get(String url) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(Math.max(1, props.requestTimeoutSeconds())))
                    .GET()
                    .build();
            HttpResponse<byte[]> response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                throw WechatMiniException.unavailable("HTTP_" + response.statusCode(), null);
            }
            return json.readTree(response.body());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw WechatMiniException.unavailable("INTERRUPTED", interrupted);
        } catch (IOException | JacksonException | IllegalArgumentException error) {
            throw WechatMiniException.unavailable("NETWORK_ERROR", error);
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, UTF_8);
    }

    private static int intValue(JsonNode node, String field) {
        if (node == null || !node.has(field) || !node.get(field).isNumber()) {
            return 0;
        }
        return node.get(field).asInt();
    }

    private static String text(JsonNode node, String field) {
        if (node == null || !node.has(field) || !node.get(field).isString()) {
            return null;
        }
        String value = node.get(field).asText();
        return value == null || value.isBlank() ? null : value;
    }
}
