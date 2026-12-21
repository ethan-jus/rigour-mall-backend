package com.rigour.mall.catalog.api;

import com.rigour.mall.catalog.api.checkout.CheckoutGiftRule;
import com.rigour.mall.catalog.api.checkout.CheckoutOffer;
import java.time.LocalDateTime;
import java.util.List;

/** 小程序预结算与提交订单所需的实时商品和买赠规则。 */
public interface CheckoutCatalog {
    /**
     * 按小程序返回的正式售卖规格编号批量查询当前可购商品。
     *
     * @param offerIds 小程序商品接口返回的正式售卖规格编号，不存在或不可售的编号不返回。
     * @param lock 提交订单时在调用方的写事务内对商品事实加共享锁。
     * @return 当前可购的货架、商品库、规格及品类事实。
     */
    List<CheckoutOffer> offers(List<String> offerIds, boolean lock);

    /**
     * 采购单展示当前公开且可参加的活动，包括尚未选购条件商品的规则。
     * @param nowUtc 规则有效期核验时间，按 UTC 解释。
     * @return 条件规格对客可售的生效活动和当前默认满赠。
     */
    List<CheckoutGiftRule> cartGiftRules(LocalDateTime nowUtc);

    /**
     * 查询与购买规格相关的有效商品买赠及当前默认满额赠。
     *
     * @param skuCodes 本单正常销售商品的 SKU 编码。
     * @param nowUtc 统一的结算核验时间，按 UTC 解释。
     * @param lock 提交订单时在调用方的写事务内对规则及相关规格加共享锁。
     * @return 有效促销条款及商品，是否达到金额和数量门槛由结算用例判断。
     */
    List<CheckoutGiftRule> giftRules(List<String> skuCodes, LocalDateTime nowUtc, boolean lock);
}
