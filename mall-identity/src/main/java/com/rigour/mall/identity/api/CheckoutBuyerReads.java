package com.rigour.mall.identity.api;

/** 小程序鉴权及下单所需的会员读取接口。 */
public interface CheckoutBuyerReads {
    /**
     * 读取当前有效会员。
     *
     * @param userId 从服务端认证会话取得的会员主键。
     * @return 有效会员资料，不存在或已冻结时返回 null。
     */
    CheckoutBuyer findActiveBuyer(long userId);

    /**
     * 锁定当前有效会员，作为该会员并发提交订单的共同锁。
     * 必须在已有写事务内调用，并在查询建单幂等回执前先取锁。
     *
     * @param userId 从服务端认证会话取得的会员主键。
     * @return 当前会员资料，不存在或已冻结时返回 null。
     */
    CheckoutBuyer lockActiveBuyer(long userId);
}
