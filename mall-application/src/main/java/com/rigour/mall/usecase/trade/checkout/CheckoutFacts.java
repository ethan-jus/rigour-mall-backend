package com.rigour.mall.usecase.trade.checkout;

import com.rigour.mall.contract.api.ContractTemplate;
import com.rigour.mall.credit.api.CreditConditions;
import com.rigour.mall.customer.api.CheckoutAddress;
import com.rigour.mall.customer.api.CheckoutClub;
import com.rigour.mall.identity.api.CheckoutBuyer;
import com.rigour.mall.trade.api.TradePaymentPolicy;

/**
 * 从各域取回的当次交易条件，不直接序列化给客户端。
 * @param buyer 当前有效的下单会员
 * @param club 已核验归属的采购俱乐部，个人采购为空
 * @param address 归属核验后的收货信息
 * @param pricing 服务端重新计算的价格
 * @param credit 可用的账期条款，现金为空
 * @param template 当前生效的合同模板，现金为空
 * @param policy 交易时限策略
 * @param remindDays 签约本文引用的当前提前提醒天数
 */
record CheckoutFacts(CheckoutBuyer buyer, CheckoutClub club, CheckoutAddress address, CheckoutPricing pricing,
                     CreditConditions credit, ContractTemplate template, TradePaymentPolicy policy, int remindDays) {}
