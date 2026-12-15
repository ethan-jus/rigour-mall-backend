package com.rigour.mall.trade.api;

/**
 * 订单独立收货地址快照。
 *
 * @param receiverName 成交快照中的收货人。
 * @param receiverPhone 快照原始联系电话，用例按权限脱敏。
 * @param provinceCode 省级区划编码。
 * @param cityCode 市级区划编码。
 * @param districtCode 区县区划编码。
 * @param detailAddress 快照详细地址。
 */
public record OrderAddress(
        String receiverName,
        String receiverPhone,
        String provinceCode,
        String cityCode,
        String districtCode,
        String detailAddress) {}
