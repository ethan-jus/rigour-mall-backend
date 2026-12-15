package com.rigour.mall.contract.api;

import java.util.List;

/** 所属领域向订单查询开放的只读数据。 */
public interface OrderContractReads {
    /** 按订单查询有效合同，未关联或已作废时返回 null。 */
    OrderAgreementRead agreement(long orderId);

    /** 按授权页批查订单合同状态及到期日，作废签约资料也用于删除保护。 */
    List<OrderAgreementFact> agreementsOnPage(List<Long> orderIds);

}
