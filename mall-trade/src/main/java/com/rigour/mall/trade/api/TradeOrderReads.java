package com.rigour.mall.trade.api;

import java.time.LocalDateTime;
import java.util.List;

/** 所属领域向订单查询开放的只读数据。 */
public interface TradeOrderReads {
    /** 按相同条件与稳定顺序分页。 */
    List<OrderHead> page(OrderReadFilters filters, long offset, int size);

    /** 统计分页之前的全部匹配订单。 */
    OrderReadStats stats(OrderReadFilters filters);

    /** 以日期和内部主键游标分批读订单，给应用层做有边界的跨领域筛选。 */
    List<OrderHead> scan(OrderReadFilters filters, LocalDateTime before, long beforeId, int size);

    /** 按正式订单号查询，无订单时返回 null。 */
    OrderHead find(String orderNo);

    /** 批量返回当前页销售商品汇总，入参非空。 */
    List<OrderGoodsSummary> goods(List<Long> orderIds);

    /** 读取订单成交销售行及赠品。 */
    List<OrderReadLine> lines(long orderId);

    /** 读取成交地址快照，无快照时返回 null。 */
    OrderAddress address(long orderId);

    /** 读取订单流转日志。 */
    List<OrderReadEvent> events(long orderId);

    /** 读取订单有效签收记录。 */
    List<OrderAcceptance> acceptances(long orderId);

    /** 按会员编号累计订单，缺少编号的历史单按主档 ID 补计，任一标识缺失时不匹配对应分支。 */
    long buyerOrderCount(String userNo, Long legacyBuyerId);
}
