package com.rigour.mall.catalog.api;

import com.rigour.mall.catalog.api.checkout.CheckoutCashDiscountRule;
import com.rigour.mall.catalog.api.checkout.CheckoutGiftRule;
import com.rigour.mall.catalog.api.checkout.CheckoutOffer;
import java.time.LocalDateTime;
import java.util.List;

/** 小程序预结算与提交订单所需的实时商品、促销及现金折扣事实。 */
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
     * 查询与购买规格相关的有效商品买赠及当前默认满额赠。
     *
     * @param skuCodes 本单正常销售商品的 SKU 编码。
     * @param nowUtc 统一的结算核验时间，按 UTC 解释。
     * @param lock 提交订单时在调用方的写事务内对规则及相关规格加共享锁。
     * @return 有效促销条款及商品，是否达到金额和数量门槛由结算用例判断。
     */
    List<CheckoutGiftRule> giftRules(List<String> skuCodes, LocalDateTime nowUtc, boolean lock);

    /**
     * 查询结算时适用于收货省份的现金折扣规则。
     *
     * @param provinceCode 收货地址的省级标准区划编码，未知时仅返回全国规则。
     * @param nowUtc 统一的结算核验时间，按 UTC 解释。
     * @param lock 提交订单时在调用方的写事务内对折扣配置加共享锁。
     * @return 生效且适用所选省份的条款，是否达到金额门槛及能否叠加由结算用例判断。
     */
    List<CheckoutCashDiscountRule> cashDiscountRules(String provinceCode, String cityCode, LocalDateTime nowUtc, boolean lock);
}
