package com.rigour.mall.config;

/**
 * 当前请求已认证的小程序会员。
 *
 * @param userId 经过小程序会话与当前会员状态校验的会员主键
 */
public record MiniBuyerPrincipal(long userId) {}
