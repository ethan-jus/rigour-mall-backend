package com.rigour.mall.customer.api;

/**
 * 下单人当前可使用的俱乐部采购主体。
 *
 * @param clubId 俱乐部内部主键。
 * @param clubCode 俱乐部业务编码。
 * @param clubName 俱乐部显示名称。
 * @param purchaseRole 买家在该俱乐部的有效采购角色，OWNER 负责人或 MANAGER 店长。
 */
public record CheckoutClubOption(long clubId, String clubCode, String clubName, String purchaseRole) {}
