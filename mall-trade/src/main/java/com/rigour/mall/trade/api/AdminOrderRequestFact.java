package com.rigour.mall.trade.api;


/**
 * 后台写请求的安全重放资料。
 *
 * @param requestHash 规范化请求内容及资源的摘要。
 * @param resultJson 事务保存的原始安全响应，尚未完成时为空。
 */
public record AdminOrderRequestFact(String requestHash, String resultJson) {}
