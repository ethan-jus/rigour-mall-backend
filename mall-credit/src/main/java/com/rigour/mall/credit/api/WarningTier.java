package com.rigour.mall.credit.api;

/**
 * 剩余自然日分档，除最低档含零外，区间均左开右闭。
 *
 * @param name 风险档位名称，必填，最多 40 个字符。
 * @param min 剩余天数下界。
 * @param max 剩余天数上界，包含该值。
 * @param color 提示颜色，十六进制 RGB。
 */
public record WarningTier(
        String name,
        Integer min,
        Integer max,
        String color) {}
