package com.rigour.mall.contract.api;

import java.util.List;
import java.util.Map;

/**
 * 仅查询已授权的订单。批量参数以内部 ID 映射销售订单号，结果按原授权 ID 归集。
 * 只有未留存编号的历史记录允许按 ID 关联。
 */
public interface OrderContractReads {
    /** 按订单查询有效合同，未关联或已作废时返回 null。 */
    OrderAgreementRead agreement(long orderId, String orderNo);

    /** 按授权页批查订单合同状态及到期日，作废签约资料也用于删除保护。 */
    List<OrderAgreementFact> agreementsOnPage(Map<Long, String> orders);

}
