package com.rigour.mall.identity.api;

/**
 * 订单使用的当前商城用户展示资料。
 *
 * @param userNo 用户业务编号。
 * @param id 商城用户内部 ID。
 * @param displayName 昵称，可为空。
 * @param phone 已验证联系电话，用例脱敏后展示。
 */
public record OrderBuyerIdentity(
        String userNo,
        long id,
        String displayName,
        String phone) {}
