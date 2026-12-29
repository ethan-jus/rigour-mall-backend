package com.rigour.mall.customer.api;

/**
 * 已验证归属的订单收货地址。交给订单模块复制为成交快照。
 *
 * @param addressId 地址簿主键，档案地址使用俱乐部主键。
 * @param receiverName 收货人，可能包含个人资料。
 * @param receiverPhone 配送联系电话，不能用于授权或订单归属判断。
 * @param provinceCode 省级区划码。
 * @param cityCode 市级区划码。
 * @param districtCode 区县区划码。
 * @param detailAddress 详细收货地址。
 * @param version 地址修改版本，用于重核预结算。
 */
public record CheckoutAddress(long addressId, String receiverName, String receiverPhone, String provinceCode,
                              String cityCode, String districtCode, String detailAddress, long version) {
    @Override
    public String toString() {
        return "CheckoutAddress[addressId=" + addressId + ", version=" + version + "]";
    }
}
