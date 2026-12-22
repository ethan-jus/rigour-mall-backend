package com.rigour.mall.integration.wechatpay;

/** 微信小程序服务端接口调用异常。凭证无效属用户输入错误，不可用属上游或配置暂不可用。 */
public final class WechatMiniException extends RuntimeException {
    public enum Kind {
        DISABLED,
        INVALID_CODE,
        INVALID_PHONE,
        UNAVAILABLE
    }

    private final Kind kind;
    private final String upstreamCode;

    WechatMiniException(Kind kind, String upstreamCode, String message) {
        super(message);
        this.kind = kind;
        this.upstreamCode = upstreamCode;
    }

    public static WechatMiniException disabled() {
        return new WechatMiniException(Kind.DISABLED, null, "微信登录能力尚未开通");
    }

    public static WechatMiniException invalidCode(String upstreamCode) {
        return new WechatMiniException(Kind.INVALID_CODE, sanitize(upstreamCode), "微信登录或手机号授权凭证无效");
    }

    public static WechatMiniException invalidPhone() {
        return new WechatMiniException(Kind.INVALID_PHONE, "INVALID_PHONE", "仅支持中国大陆手机号快速验证");
    }

    public static WechatMiniException unavailable(String upstreamCode, Throwable cause) {
        return new WechatMiniException(Kind.UNAVAILABLE, sanitize(upstreamCode), "微信服务暂不可用", cause);
    }

    private WechatMiniException(Kind kind, String upstreamCode, String message, Throwable cause) {
        super(message, cause);
        this.kind = kind;
        this.upstreamCode = upstreamCode;
    }

    public Kind kind() {
        return kind;
    }

    /** 仅保留规范化的上游错误码，不保存上游原文。 */
    public String upstreamCode() {
        return upstreamCode;
    }

    static String sanitize(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        String trimmed = code.trim();
        if (trimmed.matches("-?[0-9]{1,10}")) {
            return trimmed;
        }
        String normalized = trimmed.toUpperCase(java.util.Locale.ROOT).replaceAll("[^A-Z0-9_]", "_");
        return normalized.length() > 64 ? normalized.substring(0, 64) : normalized;
    }
}
