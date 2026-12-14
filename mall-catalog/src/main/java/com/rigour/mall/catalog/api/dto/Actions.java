package com.rigour.mall.catalog.api.dto;

/**
 * 当前员工在小程序渠道货架上的操作权限。
 *
 * @param edit 员工拥有编辑该渠道货架所需的全局权限。
 * @param changeStatus 员工拥有发布、取消发布或停售所需的全局权限。
 * @param delete 员工拥有删除未发布货架草稿所需的全局权限。
 */
public record Actions(boolean edit, boolean changeStatus, boolean delete) {}
