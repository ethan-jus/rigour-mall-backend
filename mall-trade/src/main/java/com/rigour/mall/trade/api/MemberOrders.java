package com.rigour.mall.trade.api;

import java.time.LocalDateTime;
import java.util.List;

/** 小程序会员订单。采购者与有效负责人可见范围由应用层核验，任何空范围不返回数据。 */
public interface MemberOrders {
    /** 以本人或负责门店限定业务单，按下单时间和主键游标读取。 */
    List<OrderPaymentCandidate> candidates(String userNo, List<String> managedClubs, OrderReadFilters filters,
                                           LocalDateTime before, long beforeId, int size);

    /** 无支付结果筛选时，按原授权条件直接统计、分页，不读取其他页财务记录。 */
    CandidatePage page(String userNo, List<String> managedClubs, OrderReadFilters filters, long offset, int size);

    /** @param total 授权范围内全部匹配行数
     * @param items 本页候选记录 */
    record CandidatePage(long total, List<OrderPaymentCandidate> items) {}

    /** @param id 持久化通知主键，跨实例和重试保持不变
     * @param orderNo 已核验的客户订单编号 */
    record PendingReminder(long id, String orderNo) {}

    /** 按已登记的操作游标获取待仓储回执的催发货任务。 */
    List<PendingReminder> pendingReminders(long after, int limit);

    /** 首次有效回执完成任务。若投递前订单已结束，则凭据编号为空，不计入已送达。 */
    void finishReminder(long id, String receiptNo);

    /** 已锁定本人订单，按版本和原状态取消或记录催发货，写入客户操作记录。 */
    void record(String orderNo, long version, String userNo, long buyerId, OrderWorkflowStatus from, boolean cancel);
}
