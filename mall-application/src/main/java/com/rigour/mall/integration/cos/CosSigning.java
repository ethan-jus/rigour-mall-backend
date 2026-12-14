package com.rigour.mall.integration.cos;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** 腾讯云 COS REST 签名算法，签名字段按腾讯云文档的编码和排序规则构造。 */
final class CosSigning {
    private CosSigning() {}

    static String authorization(String method, String objectPath, Map<String, String> headers,
                                CosBucketProperties bucket, Instant now, long lifetimeSeconds) {
        return signedFields(method, objectPath, headers, bucket, now, lifetimeSeconds).entrySet().stream()
                .map(field -> field.getKey() + "=" + field.getValue())
                .collect(Collectors.joining("&"));
    }

    static String presignedGetQuery(String objectPath, String host, CosBucketProperties bucket,
                                    Instant now, long lifetimeSeconds) {
        var fields = signedFields("GET", objectPath, Map.of("host", host), bucket, now, lifetimeSeconds);
        if (bucket.sessionToken() != null && !bucket.sessionToken().isBlank()) {
            fields.put("x-cos-security-token", bucket.sessionToken().strip());
        }
        return fields.entrySet().stream()
                .map(field -> field.getKey() + "=" + encode(field.getValue()))
                .collect(Collectors.joining("&"));
    }

    private static Map<String, String> signedFields(
            String method, String objectPath, Map<String, String> headers,
            CosBucketProperties bucket, Instant now, long lifetimeSeconds) {
        long start = now.getEpochSecond() - 5;
        long end = now.getEpochSecond() + lifetimeSeconds;
        String keyTime = start + ";" + end;
        // 腾讯云要求规范请求使用解码后的对象路径，Header 名和值单独做 RFC 3986 编码。
        var canonicalHeaders = new TreeMap<String, String>();
        headers.forEach((name, value) ->
                canonicalHeaders.put(encode(name.toLowerCase(Locale.ROOT)), encode(value)));
        String headerList = String.join(";", canonicalHeaders.keySet());
        String httpHeaders = canonicalHeaders.entrySet().stream()
                .map(header -> header.getKey() + "=" + header.getValue())
                .collect(Collectors.joining("&"));
        // 当前 PUT、DELETE 与 GET 调用没有业务 URL 参数，规范化请求的参数行为空。
        String httpString = method.toLowerCase(Locale.ROOT) + "\n" + objectPath + "\n\n" + httpHeaders + "\n";
        String stringToSign = "sha1\n" + keyTime + "\n" + sha1(httpString) + "\n";
        String signKey = hmac(bucket.secretKey().strip(), keyTime);

        var fields = new LinkedHashMap<String, String>();
        fields.put("q-sign-algorithm", "sha1");
        fields.put("q-ak", bucket.secretId().strip());
        fields.put("q-sign-time", keyTime);
        fields.put("q-key-time", keyTime);
        fields.put("q-header-list", headerList);
        fields.put("q-url-param-list", "");
        fields.put("q-signature", hmac(signKey, stringToSign));
        return fields;
    }

    private static String hmac(String key, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA1"));
            return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("JDK 不支持 COS 请求签名算法", exception);
        }
    }

    private static String sha1(String data) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-1").digest(data.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("JDK 不支持 COS 请求摘要算法", exception);
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8)
                .replace("+", "%20").replace("*", "%2A").replace("%7E", "~");
    }
}
