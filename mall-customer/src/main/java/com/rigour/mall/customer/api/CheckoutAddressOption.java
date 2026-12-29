package com.rigour.mall.customer.api;

/**
 * 已按当前买家选择主体过滤的地址簿数据。
 *
 * @param addressId 地址簿主键，档案地址使用俱乐部主键。
 * @param version 当前地址版本。
 * @param receiverName 收货姓名。
 * @param receiverPhone 配送联系电话，仅限授权使用，展示方须脱敏。
 * @param provinceCode 省级行政区划编码。
 * @param cityCode 市级行政区划编码。
 * @param districtCode 区县级行政区划编码。
 * @param detailAddress 配送详细地址。
 * @param defaultAddress 当前主体默认收货地址。
 */
public record CheckoutAddressOption(long addressId, String receiverName, String receiverPhone, String provinceCode,
                                    String cityCode, String districtCode, String detailAddress, boolean defaultAddress,
                                    long version) {
    @Override
    public String toString() {
        return "CheckoutAddressOption[addressId=" + addressId + ", defaultAddress=" + defaultAddress + "]";
    }
}
