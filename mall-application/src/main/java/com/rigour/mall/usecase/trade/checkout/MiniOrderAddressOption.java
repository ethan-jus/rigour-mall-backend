package com.rigour.mall.usecase.trade.checkout;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 当前采购主体可选的收货地址。
 *
 * @param addressId 地址ID的十进制字符串。
 * @param receiverName 收货人名字。
 * @param receiverPhone 仅供选择地址展示的脱敏联系电话。
 * @param provinceCode 省级区划码。
 * @param cityCode 市级区划码。
 * @param districtCode 区县级区划码。
 * @param detailAddress 有权使用的配送地址。
 * @param isDefault 是否为当前采购主体默认地址。
 */
public record MiniOrderAddressOption(
        @Schema(description = "地址ID，以十进制字符串传输。") String addressId,
        @Schema(description = "当前主体有权使用的收货人。") String receiverName,
        @Schema(description = "已脱敏联系电话。") String receiverPhone,
        @Schema(description = "省级区划码。") String provinceCode,
        @Schema(description = "市级区划码。") String cityCode,
        @Schema(description = "区县级区划码。") String districtCode,
        @Schema(description = "当前采购主体获准使用的配送详细地址。") String detailAddress,
        @Schema(description = "是否为当前主体默认地址。") boolean isDefault) {}
