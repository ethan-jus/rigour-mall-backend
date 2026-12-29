package com.rigour.mall.customer.api;

/** 会员本人的收货地址簿。会员编号只取已认证的会话。 */
public interface PersonalAddresses {
    /** 新建个人地址并返回主键。收件人或省市区组合无效时拒绝写入。 */
    long create(long userId, Details details);

    /** 局部更新本人有效地址，返回新版本。不存在或越权返回 404，版本过期返回 409。 */
    long update(long userId, long addressId, long version, Details changes);

    /** 逻辑删除本人有效地址。不存在或越权返回 404，版本过期返回 409。 */
    void delete(long userId, long addressId, long version);

    /** 修改时 null 代表保留原值，尤其不能用展示用的脱敏号码覆盖原电话。 */
    record Details(String receiverName, String receiverPhone, String provinceCode, String cityCode,
                   String districtCode, String detailAddress) {
        @Override
        public String toString() {
            return "Details[收货资料已隐藏]";
        }
    }
}
