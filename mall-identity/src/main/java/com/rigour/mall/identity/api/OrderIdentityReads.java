package com.rigour.mall.identity.api;

import java.util.List;

/** 所属领域向订单查询开放的只读数据。 */
public interface OrderIdentityReads {
    /** 批量按已授权订单中的用户 ID 查询。 */
    List<OrderBuyerIdentity> buyers(List<Long> ids);

    /** 按当前展示名或商城用户编号查询。 */
    List<Long> matchBuyerIds(String keyword);

    /** 查询订单事件人员名称，不返回员工凭据。 */
    List<OrderDisplayName> staffNames(List<Long> ids);
}
