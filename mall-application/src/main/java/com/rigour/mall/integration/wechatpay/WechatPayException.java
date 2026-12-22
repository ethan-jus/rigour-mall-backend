package com.rigour.mall.integration.wechatpay;

/** 微信支付渠道调用异常。rejected 表示上游明确业务拒绝，unknown 表示超时、网络或上游异常、结果不明。 */
public final class WechatPayException extends RuntimeException {
    public enum Kind {
        DISABLED,
        REJECTED,
        UNKNOWN
    }

    private final Kind kind;
    private final String upstreamCode;

    WechatPayException(Kind kind, String upstreamCode, String message) {
        super(message);
        this.kind = kind;
        this.upstreamCode = upstreamCode;
    }

    public static WechatPayException disabled() {
        return new WechatPayException(Kind.DISABLED, null, "微信支付暂未开通");
    }

    public static WechatPayException rejected(String upstreamCode) {
        return new WechatPayException(Kind.REJECTED, sanitize(upstreamCode), "微信支付渠道拒绝本次请求");
    }

    public static WechatPayException unknown(String message) {
        return new WechatPayException(Kind.UNKNOWN, null, message);
    }

    public Kind kind() {
        return kind;
    }

    /** 仅保留上游错误码，不保存上游原文。 */
    public String upstreamCode() {
        return upstreamCode;
    }

    private static String sanitize(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        String trimmed = code.trim();
        return trimmed.length() > 64 ? trimmed.substring(0, 64) : trimmed;
    }
}
