package com.rigour.mall.customer.api;

import java.util.List;

/** 所属领域向订单查询开放的只读数据。 */
public interface OrderClubReads {
    /** 按授权订单中的俱乐部编号批量查询，仅缺少编号的历史订单提供内部 ID，未匹配的档案不返回。 */
    List<OrderClubIdentity> clubs(List<String> clubCodes, List<Long> legacyIds);

    /** 按俱乐部名称或编号查询，未匹配时返回空列表，不返回联系方式。 */
    List<OrderClubKey> matchClubKeys(String keyword);
}
