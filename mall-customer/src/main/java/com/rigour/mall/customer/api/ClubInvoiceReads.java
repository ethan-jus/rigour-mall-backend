package com.rigour.mall.customer.api;

import com.rigour.mall.customer.api.ClubDirectory.ClubInvoiceItem;
import java.util.List;

/** 已授权俱乐部档案的开票记录，由应用层汇总财务开票事实与订单归属。 */
public interface ClubInvoiceReads {
    /** 按俱乐部编号分页，保留原申请记录和顺序，关联订单限当前俱乐部。 */
    List<ClubInvoiceItem> forClub(String clubCode, long offset);
}
