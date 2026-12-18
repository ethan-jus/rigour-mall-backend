package com.rigour.mall.contract.api;

import java.util.List;
import java.util.Map;

/**
 * 仅查询已授权的订单。批量参数以内部 ID 映射销售订单号，结果按原授权 ID 归集。
 * 订单号用于跨域关联，订单主键仅用于归并本次授权查询的结果。
 */
public interface OrderContractReads {
    /** 按订单查询有效合同，未关联或已作废时返回 null。 */
    OrderAgreementRead agreement(String orderNo);

    /** 按授权页批查订单合同状态及到期日，作废签约资料也用于删除保护。 */
    List<OrderAgreementFact> agreementsOnPage(Map<Long, String> orders);
    /** 收款或退货时，在当前事务中锁定原单合同以复核实际签约事实。 */
    List<OrderAgreementFact> lockAgreements(Map<Long, String> orders);
}
