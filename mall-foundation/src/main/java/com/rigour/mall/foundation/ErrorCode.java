package com.rigour.mall.foundation;

/**
 * 全系统统一机器可读业务错误码，与 HTTP 状态码一一对应。
 */
public enum ErrorCode {
    VALIDATION_FAILED(400),
    INVALID_PARAMETER(400),
    /** 上传内容不符合商品效果图格式。 */
    INVALID_IMAGE(400),
    UNAUTHENTICATED(401),
    TOKEN_EXPIRED(401),
    FORBIDDEN(403),
    NOT_FOUND(404),
    /** 同一买家的幂等键已经提交了其他订单内容。 */
    IDEMPOTENCY_KEY_REUSED(409),
    /** 报价已用、失效或交易条件已发生变化。 */
    QUOTE_CHANGED(409),
    /** 提交内容与预结算确认的购买范围不一致。 */
    QUOTE_SCOPE_MISMATCH(409),
    /** 负责人审批凭证缺失、无效或与本次报价不符。 */
    ORDER_APPROVAL_TOKEN_INVALID(403),
    VERSION_CONFLICT(409),
    DUPLICATE_RESOURCE(409),
    STATE_CONFLICT(409),
    /** 已发布或状态不再允许删除的货架不能移除。 */
    LISTING_NOT_DELETABLE(409),
    /** multipart 文件或请求体超过允许大小。 */
    PAYLOAD_TOO_LARGE(413),
    RATE_LIMITED(429),
    ACCOUNT_LOCKED(429),
    INTERNAL_ERROR(500),
    /** 下单负责人验证短信通道尚未配置。 */
    ORDER_SMS_UNAVAILABLE(503),
    /** 未收到下单负责人验证短信的有效受理回执。 */
    ORDER_SMS_UPSTREAM_FAILURE(502),
    /** 台球查询超时、认证失败或响应与协议不符。 */
    HAWK_UPSTREAM_FAILURE(502),
    /** 鹰眼查询缺少所需的服务地址或密钥。 */
    HAWK_UNAVAILABLE(503),
    /** 商城已尝试调用对象存储，上游未成功完成操作。 */
    OBJECT_STORAGE_UPSTREAM_FAILURE(502),
    /** 所需存储桶未启用或配置缺失。 */
    OBJECT_STORAGE_UNAVAILABLE(503),
    /** 微信渠道上游调用失败或返回异常。 */
    WECHAT_UPSTREAM_FAILURE(502),
    /** 微信渠道未启用或凭证尚未配置。 */
    WECHAT_UNAVAILABLE(503);

    private final int httpStatus;

    ErrorCode(int httpStatus) {
        this.httpStatus = httpStatus;
    }

    public int httpStatus() {
        return this.httpStatus;
    }
}
