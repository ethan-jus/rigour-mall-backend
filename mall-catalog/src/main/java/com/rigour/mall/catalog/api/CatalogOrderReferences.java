package com.rigour.mall.catalog.api;

import java.util.List;
import java.util.Set;

/** 订单引用由应用层按批查询。即使历史草稿的首次发布时间缺失，也不能删除已下单的货架或赠品规则。 */
public interface CatalogOrderReferences {
    /** 返回已被订单明细引用的货架编号，包含历史编号对应的现行货架。 */
    Set<String> orderedListings(List<String> numbers);

    /** 返回已被订单赠品引用的买赠规则编号，包含历史编号对应的现行规则。 */
    Set<String> orderedPromotions(List<String> numbers);
}
