package com.rigour.mall.integration.hawk;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.hawk.api.HawkError;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/** 只向配置的台球服务发起请求，不转发商城令牌、上游错误正文或重定向。 */
@Component
public final class HawkTransport implements AutoCloseable {
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private final ObjectMapper json;
    private final String baseUrl;
    private final String serviceSecret;
    private final String personalSecret;
    @Value("${MALL_HAWK_RENEWAL_SECRET:}")
    private String renewalSecret;

    HawkTransport(ObjectMapper json, @Value("${mall.hawk.base-url}") String baseUrl,
                  @Value("${mall.hawk.service-secret}") String serviceSecret,
                  @Value("${mall.hawk.personal-secret}") String personalSecret) {
        this.json = json;
        this.baseUrl = baseUrl;
        this.serviceSecret = serviceSecret;
        this.personalSecret = personalSecret;
    }

    public JsonNode post(String resource, long actorId, ObjectNode query) {
        boolean personal = resource.equals("users") || resource.equals("players")
                || resource.equals("activities") || resource.equals("renewal-records");
        String secret = personal ? personalSecret : serviceSecret;
        if (secret.equals(renewalSecret) || secret.isBlank() || secret.getBytes(UTF_8).length < 32 || serviceSecret.equals(personalSecret)) {
            throw unavailable();
        }
        return exchange("/internal/hawk/v1/" + resource, resource, actorId, secret, query,
                query.path("export").asBoolean(false), false);
    }

    /** 会员范围只读沿用基础服务密钥，路径与员工全量查询分离；手机号只在签名正文中传输。 */
    JsonNode postMember(String resource, long memberId, ObjectNode query) {
        if (serviceSecret.equals(renewalSecret) || serviceSecret.isBlank() || serviceSecret.getBytes(UTF_8).length < 32
                || serviceSecret.equals(personalSecret)) {
            throw unavailable();
        }
        return exchange("/internal/hawk/v1/member/" + resource, resource, memberId, serviceSecret, query, false, true);
    }

    public JsonNode renewal(String action, long actorId, ObjectNode query) {
        if (renewalSecret == null || renewalSecret.isBlank() || renewalSecret.getBytes(UTF_8).length < 32
                || renewalSecret.equals(serviceSecret) || renewalSecret.equals(personalSecret)) {
            throw unavailable();
        }
        return exchange("/internal/hawk/v1/renewal/" + action, "renewal", actorId, renewalSecret, query, false, true);
    }

    private JsonNode exchange(String path, String resource, long actorId, String secret, ObjectNode query,
                              boolean export, boolean member) {
        String time = Long.toString(Instant.now().getEpochSecond());
        String nonce = UUID.randomUUID().toString();
        byte[] body = json.writeValueAsBytes(query);
        // 签名使用应用内路径，网关或容器的 context-path 只进入目标地址。
        String prefix = "POST\n" + path + "\n" + actorId + "\n" + time + "\n" + nonce + "\n";
        int timeout = export ? 25 : 8;
        var request = HttpRequest.newBuilder(endpoint(path))
                .timeout(Duration.ofSeconds(timeout))
                .header("Content-Type", "application/json")
                .header("X-Hawk-Actor", Long.toString(actorId))
                .header("X-Hawk-Time", time)
                .header("X-Hawk-Nonce", nonce)
                .header("X-Hawk-Signature", sign(secret, prefix, body))
                .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                .build();
        var pending = http.sendAsync(request, BodyHandlers.limiting(
                BodyHandlers.ofByteArray(), (export ? 8 : 1) * 1024 * 1024));
        try {
            // 约束整个响应的耗时，包含收到响应头后仍在传输的正文。
            var response = pending.get(timeout, TimeUnit.SECONDS);
            if ("renewal".equals(resource)) {
                switch (response.statusCode()) {
                    case 400 -> throw BizException.badRequest("请核对续约设备、套餐和目标年月");
                    case 403 -> throw BizException.forbidden("请核对俱乐部管理权限及下单账号");
                    case 404 -> throw BizException.notFound("续约订单不存在或已失效");
                    case 409 -> throw BizException.stateConflict("报价或订单状态已变化，请刷新并核对支付结果");
                    default -> { }
                }
            }
            if (response.statusCode() == 400) {
                if (member) {
                    throw BizException.badRequest("请检查查询条件");
                }
                throw BizException.badRequest(export ? "导出条件无效或超过 5000 行，请缩小筛选范围" : "请检查鹰眼查询条件");
            }
            if (response.statusCode() == 404 && member) {
                throw HawkError.MEMBER_CLUB_NOT_VISIBLE.exception();
            }
            if (response.statusCode() == 404 && (resource.equals("devices") || resource.equals("activities")
                    || resource.equals("players") || resource.equals("renewals") || resource.equals("status-events"))) {
                throw BizException.notFound("查询对象不存在或关联已变更，请刷新列表");
            }
            if (response.statusCode() != 200) {
                throw failure();
            }
            JsonNode root = json.readTree(response.body());
            if (root == null || !root.path("code").isIntegralNumber() || root.path("code").asLong() != 0
                    || !root.path("data").isObject()) {
                throw failure();
            }
            return root.get("data");
        } catch (InterruptedException e) {
            pending.cancel(true);
            Thread.currentThread().interrupt();
            throw failure();
        } catch (TimeoutException | ExecutionException | JacksonException e) {
            pending.cancel(true);
            throw failure();
        }
    }

    private URI endpoint(String path) {
        try {
            URI base = URI.create(baseUrl);
            boolean local = "http".equalsIgnoreCase(base.getScheme())
                    && ("127.0.0.1".equals(base.getHost()) || "[::1]".equals(base.getHost()));
            if (base.getHost() == null || base.getRawUserInfo() != null || base.getRawQuery() != null
                    || base.getRawFragment() != null || base.getPort() > 65535
                    || (!local && !"https".equalsIgnoreCase(base.getScheme()))) {
                throw unavailable();
            }
            return URI.create(baseUrl.replaceFirst("/$", "") + path);
        } catch (IllegalArgumentException e) {
            throw unavailable();
        }
    }

    private String sign(String secret, String prefix, byte[] body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(UTF_8), "HmacSHA256"));
            mac.update(prefix.getBytes(UTF_8));
            return HexFormat.of().formatHex(mac.doFinal(body));
        } catch (GeneralSecurityException e) {
            throw unavailable();
        }
    }

    private BizException unavailable() {
        return new BizException(ErrorCode.HAWK_UNAVAILABLE, "鹰眼查询配置不可用，请联系管理员");
    }

    public static BizException failure() {
        return new BizException(ErrorCode.HAWK_UPSTREAM_FAILURE, "台球服务暂时不可用，请稍后重试");
    }

    @Override
    public void close() {
        http.close();
    }
}
