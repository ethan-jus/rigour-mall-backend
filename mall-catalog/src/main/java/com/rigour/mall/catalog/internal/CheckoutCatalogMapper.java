package com.rigour.mall.catalog.internal;

import com.rigour.mall.catalog.api.checkout.CheckoutCashDiscountRule;
import com.rigour.mall.catalog.api.checkout.CheckoutOffer;
import com.rigour.mall.catalog.internal.model.CheckoutGiftItemRow;
import com.rigour.mall.catalog.internal.model.CheckoutGiftRuleHead;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 提供小程序结算的商品快照、当前促销明细和现金折扣条款。 */
@Mapper
interface CheckoutCatalogMapper {
    /** 批量读取当前正式货架对应的可售规格。 */
    List<CheckoutOffer> offers(@Param("offerIds") List<String> offerIds, @Param("lock") boolean lock);

    /** 读取所购规格涉及的有效规则主体及有效默认规则主体。 */
    List<CheckoutGiftRuleHead> giftHeads(@Param("skuCodes") List<String> skuCodes,
                                       @Param("nowUtc") LocalDateTime nowUtc, @Param("lock") boolean lock);

    /** 批量读取规则关联的、商品主档有效的门槛及赠品规格。 */
    List<CheckoutGiftItemRow> giftItems(@Param("ruleNos") List<String> ruleNos, @Param("lock") boolean lock);

    /** 读取结算时间内适用当前省份的现金折扣条款。 */
    List<CheckoutCashDiscountRule> cashDiscountRules(@Param("provinceCode") String provinceCode, @Param("cityCode") String cityCode,
                                                     @Param("nowUtc") LocalDateTime nowUtc,
                                                     @Param("lock") boolean lock);
}
