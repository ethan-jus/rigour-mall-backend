package com.rigour.mall.credit.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** 站内记录本身即小程序可查询的提醒，不触发外部消息。 */
public interface CreditInbox {
    /** 按原订单号批量查询发出进度，时间按北京时间自然日计算。 */
    Map<String, Progress> progress(List<String> orders);

    /** 调用方须在订单及应收已锁定、身份和余额核对通过的同一事务内写入。 */
    void post(String orderNo, String clubCode, String node, LocalDate due, BigDecimal unpaid);

    /**
     * @param orderNo 原账期单号
     * @param early 已发送提前提醒，配置变更不重发
     * @param dueDay 已发送到期日提醒
     * @param lastOverdue 最近一次逾期提醒日，未发送时为空
     */
    record Progress(String orderNo, boolean early, boolean dueDay, LocalDate lastOverdue) {}
}
