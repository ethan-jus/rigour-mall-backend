package com.rigour.mall.integration.wechatpay;

import java.util.Set;

/**
 * 微信支付 APIv3 错误码分类。真实错误码以联调实测校准，白名单不经实测不扩大。
 * 不在“明确参数拒绝”白名单内的业务拒绝一律先查单再决定，避免重复支付。
 */
public final class WechatPayErrors {
    private WechatPayErrors() {}

    /** 仅参数校验失败可证明请求未建单，允许把本地流水置为失败。 */
    public static final Set<String> PARAM_REJECTED = Set.of("PARAM_ERROR");

    /** 加签或权限配置错误：保留流水并告警，不置失败也不换单号重试。 */
    public static final Set<String> CONFIG_ERRORS = Set.of("SIGN_ERROR", "NO_AUTH");

    /** 上游繁忙或限频：保留流水待重试。 */
    public static final Set<String> RETRYABLE = Set.of("SYSTEM_ERROR", "FREQUENCY_LIMITED");

    /** 订单已存在或状态冲突类业务码，必须先查单确认。 */
    public static final Set<String> ORDER_STATES = Set.of("OUT_TRADE_NO_USED", "ORDERPAID", "ORDER_PAID",
            "ORDER_CLOSED", "ORDER_NOT_EXIST", "INVALID_REQUEST");

    /** 退款查询确认渠道从未受理的业务码。 */
    public static final Set<String> REFUND_NOT_EXISTS = Set.of("RESOURCE_NOT_EXISTS");
}
