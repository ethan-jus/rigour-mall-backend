package com.rigour.mall.identity.api;

import com.rigour.mall.identity.api.UserDirectory.UserInvoiceItem;
import java.util.List;

/** 已授权用户档案的开票记录，由应用层汇总财务开票事实与订单归属。 */
public interface UserInvoiceReads {
    /** 按用户编号分页，保留原申请记录和顺序，关联订单限当前用户。 */
    List<UserInvoiceItem> forUser(String userNo, long offset);
}
