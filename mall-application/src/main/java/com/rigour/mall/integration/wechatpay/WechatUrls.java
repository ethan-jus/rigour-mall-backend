package com.rigour.mall.integration.wechatpay;

import java.net.URI;
import java.net.URISyntaxException;

/** 微信渠道地址校验。只接受 HTTPS；测试可显式允许回环地址上的 HTTP。 */
final class WechatUrls {
    private WechatUrls() {}

    static boolean validBaseUrl(String value, boolean allowLoopbackHttp) {
        URI uri = parse(value);
        if (uri == null || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null) {
            return false;
        }
        String host = uri.getHost();
        if (host == null || host.isBlank() || !allowedScheme(uri.getScheme(), host, allowLoopbackHttp)) {
            return false;
        }
        String path = uri.getRawPath();
        return path == null || path.isEmpty() || "/".equals(path);
    }

    static boolean validNotifyUrl(String value) {
        URI uri = parse(value);
        if (uri == null || uri.getRawUserInfo() != null || uri.getRawFragment() != null) {
            return false;
        }
        String host = uri.getHost();
        return host != null && !host.isBlank() && "https".equalsIgnoreCase(uri.getScheme());
    }

    static String normalizeBaseUrl(String value) {
        String trimmed = value == null ? "" : value.trim();
        return trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
    }

    private static boolean allowedScheme(String scheme, String host, boolean allowLoopbackHttp) {
        if ("https".equalsIgnoreCase(scheme)) {
            return true;
        }
        return allowLoopbackHttp && "http".equalsIgnoreCase(scheme) && isLoopback(host);
    }

    private static boolean isLoopback(String host) {
        return "127.0.0.1".equals(host) || "localhost".equalsIgnoreCase(host)
                || "[::1]".equals(host) || "::1".equals(host);
    }

    private static URI parse(String value) {
        if (value == null || value.isBlank() || !value.equals(value.trim()) || value.chars().anyMatch(Character::isWhitespace)) {
            return null;
        }
        try {
            return new URI(value);
        } catch (URISyntaxException ex) {
            return null;
        }
    }
}
