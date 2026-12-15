package com.rigour.mall.trade.api;

/**
 * 本次下单冻结的收货地址。
 *
 * @param sourceAddressId 已鉴权的来源地址簿 ID。
 * @param receiverName 下单时的收货人姓名。
 * @param receiverPhone 下单时的收货手机号。
 * @param provinceCode 下单时的省级行政区划编码。
 * @param cityCode 下单时的市级行政区划编码。
 * @param districtCode 下单时的区县级行政区划编码。
 * @param detailAddress 下单时的详细收货地址。
 */
public record OrderSubmissionAddress(long sourceAddressId, String receiverName, String receiverPhone,
                                     String provinceCode, String cityCode, String districtCode, String detailAddress) {}
