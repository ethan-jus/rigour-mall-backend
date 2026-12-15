package com.rigour.mall.trade.api;

/**
 * 买家同一请求已成交时保存的防重凭据与结果。
 *
 * @param requestHash 原规范化下单内容的 SHA-256 十六进制摘要。
 * @param clubCode 首次成交锁定的采购俱乐部编号，个人订单为空。
 * @param receipt 首次成交编号、版本与报价数据。
 */
public record OrderSubmissionClaim(String requestHash, String clubCode, OrderSubmissionReceipt receipt) {}
