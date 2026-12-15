package com.rigour.mall.identity.api;

import java.util.List;

/** 所属领域向订单查询开放的只读数据。 */
public interface OrderIdentityReads {
    /** 按授权订单中的用户编号批量查询，仅缺少编号的历史订单提供内部 ID，未匹配的档案不返回。 */
    List<OrderBuyerIdentity> buyers(List<String> userNos, List<Long> legacyIds);

    /** 按用户名称或编号查询，未匹配时返回空列表，不返回联系方式。 */
    List<OrderBuyerKey> matchBuyerKeys(String keyword);

    /** 查询订单事件人员名称，不返回员工凭据。 */
    List<OrderDisplayName> staffNames(List<Long> ids);
}
