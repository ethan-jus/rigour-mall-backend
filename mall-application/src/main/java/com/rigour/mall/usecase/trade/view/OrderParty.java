package com.rigour.mall.usecase.trade.view;

import io.swagger.v3.oas.annotations.media.Schema;
/**
 * 下单人与收货地址快照的展示资料。
 *
 * @param buyerName 当前用户昵称。
 * @param buyerPhone 脱敏后买家电话。
 * @param clubName 俱乐部当前名称。
 * @param receiverName 订单收货快照中的收货人。
 * @param receiverPhone 脱敏后收货电话。
 * @param buyerLevelName 俱乐部当前等级名称。
 * @param buyerOrderCount 同一买家的商城历史订单数。
 * @param registrationSource 可证实的账号注册来源。
 * @param shippingAddress 订单快照中的详细地址。
 * @param provinceCode 收货快照省份编码。
 * @param cityCode 收货快照城市编码。
 * @param districtCode 收货快照区县编码。
 */
public record OrderParty(
        @Schema(description = "当前用户昵称。") String buyerName,
        @Schema(description = "脱敏后买家电话。") String buyerPhone,
        @Schema(description = "俱乐部当前名称。") String clubName,
        @Schema(description = "订单收货快照中的收货人。") String receiverName,
        @Schema(description = "脱敏后收货电话。") String receiverPhone,
        @Schema(description = "俱乐部当前等级名称。") String buyerLevelName,
        @Schema(description = "同一买家的商城历史订单数。") long buyerOrderCount,
        @Schema(description = "可证实的账号注册来源。") String registrationSource,
        @Schema(description = "订单快照中的详细地址。") String shippingAddress,
        @Schema(description = "收货快照省份编码。") String provinceCode,
        @Schema(description = "收货快照城市编码。") String cityCode,
        @Schema(description = "收货快照区县编码。") String districtCode) {}
