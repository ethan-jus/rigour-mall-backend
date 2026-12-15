package com.rigour.mall.customer.api;

import java.util.List;

/** 所属领域向订单查询开放的只读数据。 */
public interface OrderClubReads {
    /** 批量查询已授权订单的俱乐部展示资料。 */
    List<OrderClubIdentity> clubs(List<Long> ids);

    /** 按当前俱乐部名称或业务编码查询。 */
    List<Long> matchClubIds(String keyword);
}
