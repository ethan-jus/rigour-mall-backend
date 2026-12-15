package com.rigour.mall.finance.api;

/**
 * 订单最新退款流水。
 *
 * @param refundNo 退款业务编号。
 * @param status 当前退款流水状态。
 */
public record OrderRefundRead(
        String refundNo,
        String status) {}
