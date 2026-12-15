package com.rigour.mall.customer.api;

/** 小程序下单使用的俱乐部采购资格和收货地址读取。 */
public interface CheckoutCustomerReads {
    /**
     * 读取会员自己的个人地址。
     *
     * @param userId 已认证会员主键。
     * @param addressId 待读取地址的主键。
     * @param lock 提交事务中传 true，以共享锁保护本次地址快照。
     * @return 当前会员可用的地址，找不到或地址不属于该会员时返回 null。
     */
    CheckoutAddress personalAddress(long userId, long addressId, boolean lock);

    /**
     * 查询当前会员在指定俱乐部的有效采购角色与计价资料。
     *
     * @param userId 已认证会员主键。
     * @param verifiedPhone 该会员由身份模块返回的已核验手机号。
     * @param clubId 待下单的俱乐部主键。
     * @param lock 提交事务中传 true，以共享锁复核俱乐部及授权。
     * @return 获得采购授权的俱乐部。停用或无当前有效采购角色时返回 null。
     */
    CheckoutClub club(long userId, String verifiedPhone, long clubId, boolean lock);

    /**
     * 在会员可采购的指定俱乐部中读取未删除地址。
     *
     * @param userId 已认证会员主键。
     * @param verifiedPhone 该会员由身份模块返回的已核验手机号。
     * @param clubId 待下单的俱乐部主键。
     * @param addressId 待读取地址的主键。
     * @param lock 提交事务中传 true，以共享锁保护地址和授权。
     * @return 有权使用的指定俱乐部地址，越界或无有效地址时返回 null。
     */
    CheckoutAddress clubAddress(long userId, String verifiedPhone, long clubId, long addressId, boolean lock);
}
