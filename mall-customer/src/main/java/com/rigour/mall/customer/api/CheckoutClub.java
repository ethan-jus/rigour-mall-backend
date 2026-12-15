package com.rigour.mall.customer.api;

import java.math.BigDecimal;

/**
 * 已核验当前会员采购权限的俱乐部下单资料。
 *
 * @param clubId 俱乐部主键。
 * @param clubCode 俱乐部业务编号。
 * @param clubName 俱乐部显示名称。
 * @param purchaseRole 有效采购角色，OWNER 负责人或 MANAGER 店长。
 * @param salesOwnerId 归属销售员工主键，可空。
 * @param levelDiscountRate 当前有效等级折扣系数，无可用折扣时为空。
 * @param creditAllowed 当前采购角色允许选择账期，实际授信资格另由账期模块校验。
 * @param ownerApprovalRequired 当前俱乐部订单是否需要负责人验证。
 * @param ownerPhone 当前有效负责人的登记手机号码，无可用负责人时为空。仅供服务端核验。
 */
public record CheckoutClub(long clubId, String clubCode, String clubName, String purchaseRole, Long salesOwnerId,
                           BigDecimal levelDiscountRate, boolean creditAllowed, boolean ownerApprovalRequired,
                           String ownerPhone) {
    @Override
    public String toString() {
        return "CheckoutClub[clubId=" + clubId + ", purchaseRole=" + purchaseRole + "]";
    }
}
