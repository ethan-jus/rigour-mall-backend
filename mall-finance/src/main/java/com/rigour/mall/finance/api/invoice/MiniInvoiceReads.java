package com.rigour.mall.finance.api.invoice;

import com.rigour.mall.finance.api.InvoiceStatus;
import java.time.LocalDateTime;
import java.util.List;

/** 小程序销项开票只读接口。会员编号必须来自登录会话，不能由客户端指定。 */
public interface MiniInvoiceReads {
    /** 统计本人的有效申请，状态为空时统计待开和已开，以申请为单位计数。 */
    long count(String userNo, InvoiceStatus status);

    /** 查询本人申请的指定页，或按申请号单查。无权查看返回空列表，分页不读取私桶引用。 */
    List<MiniInvoiceRecord> rows(String userNo, InvoiceStatus status, String requestNo, long offset, int size);

    /** 按申请时间和主键倒序分批读取，供跨模块核对关联归属与分摊后统一计数、分页。 */
    List<MiniInvoiceRecord> scan(String userNo, InvoiceStatus status, LocalDateTime before, long beforeId, int size);

    /** 仅由已通过本人授权的详情调用，按时间返回公开办理节点，无记录返回空列表。 */
    List<MiniInvoiceEvent> history(String userNo, String requestNo);
}
