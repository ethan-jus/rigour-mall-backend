package com.rigour.mall.catalog.api.dto;

/**
 * 货架图集中的一张图片。
 *
 * @param file_key 对象存储中的图片键，保存为相对对象键。
 * @param url 供客户端访问的稳定公开 HTTPS 图片链接。公开交付未配置或对象键不在公开命名空间时为空。
 * @param sortOrder 图集内的展示顺序，从 0 开始，数值越小越靠前。
 */
public record Image(String file_key, String url, int sortOrder) {}
