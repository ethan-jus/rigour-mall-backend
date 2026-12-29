package com.rigour.mall.customer.api;

import java.util.List;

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

    /** 当前会员在指定店铺实际生效的采购角色姓名，按与 club 相同的优先级选取。 */
    String purchaseName(long userId, String verifiedPhone, long clubId, boolean lock);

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

    /** 读取所选俱乐部档案地址，收货人取本人在该店的有效采购角色。无权限或档案不完整返回 null，提交时加共享锁。 */
    CheckoutAddress clubProfileAddress(long userId, String verifiedPhone, long clubId, boolean lock);

    /** 读取已核验会员当前可用的采购俱乐部，同一俱乐部有多个角色时仅保留优先角色。 */
    List<CheckoutClubOption> purchaseClubs(long userId, String verifiedPhone);

    /** 读取当前会员本人有效收货地址，默认地址优先。 */
    List<CheckoutAddressOption> personalAddresses(long userId);

    /** 读取会员在所选俱乐部中有权使用的有效收货地址，默认地址优先。 */
    List<CheckoutAddressOption> clubAddresses(long userId, String verifiedPhone, long clubId);

    /** 仅在已核实原下单用户的请求重放中，按原俱乐部编码还原请求摘要所用的 ID，包含已停用档案。 */
    Long originalClubId(String clubCode);

    /**
     * 按已核验手机号查找当前启用俱乐部下有效的负责人或店长登记姓名。
     * 跨俱乐部多条匹配时 OWNER 优先于 MANAGER，再按最新生效时间与主键倒序取一条。
     */
    String preferredMemberName(long userId, String verifiedPhone);
}
