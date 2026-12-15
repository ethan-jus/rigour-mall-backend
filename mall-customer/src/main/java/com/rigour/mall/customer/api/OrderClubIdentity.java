package com.rigour.mall.customer.api;

/**
 * 订单俱乐部当前展示资料。
 *
 * @param clubCode 俱乐部业务编号。
 * @param id 俱乐部内部 ID。
 * @param name 俱乐部当前档案名。
 * @param levelName 当前生效俱乐部等级名称。
 */
public record OrderClubIdentity(
        String clubCode,
        long id,
        String name,
        String levelName) {}
