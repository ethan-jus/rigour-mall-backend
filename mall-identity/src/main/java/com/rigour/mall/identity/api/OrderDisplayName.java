package com.rigour.mall.identity.api;

/**
 * 用于订单事件的员工姓名。
 *
 * @param id 员工内部 ID。
 * @param name 员工展示名。
 */
public record OrderDisplayName(
        long id,
        String name) {}
