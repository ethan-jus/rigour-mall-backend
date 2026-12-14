package com.rigour.mall.catalog.api.dto;

/**
 * 商城商品目录及后台选项使用的品类信息。
 *
 * @param categoryCode 商品库品类的业务编码，供查询过滤和商品关联。
 * @param categoryName 商品库维护的品类名称。
 * @param sortOrder 品类展示顺序，数值越小越靠前，同值按内部品类 ID 排序。
 */
public record Category(String categoryCode, String categoryName, int sortOrder) {}
