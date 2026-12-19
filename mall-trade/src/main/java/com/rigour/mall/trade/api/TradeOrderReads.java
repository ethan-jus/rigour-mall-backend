package com.rigour.mall.trade.api;

import java.time.LocalDateTime;
import java.util.List;

/** 所属领域向订单查询开放的只读数据。 */
public interface TradeOrderReads {
    /** 从授权应收单关联的非空订单号中筛出账期订单，不加载地址和价格快照。 */
    List<String> creditOrders(List<String> orderNos);

    /** 按授权范围内的非空订单号批量查询，使用下单时间和主键稳定倒序。 */
    List<OrderHead> heads(List<String> orderNos);

    /** 只读批次内的订单结算依据，按下单时间和主键推进游标。 */
    List<OrderPaymentCandidate> paymentCandidates(OrderReadFilters filters, LocalDateTime before, long beforeId, int size);

    /** 按正式订单号查询，无订单时返回 null。 */
    OrderHead find(String orderNo);

    /** 批量返回当前页销售商品汇总，入参非空。 */
    List<OrderGoodsSummary> goods(List<Long> orderIds);

    /** 按授权范围内非空订单号批查所有实购和赠品行的默认仓。 */
    List<OrderDefaultWarehouse> defaultWarehouses(List<String> orderNos);

    /** 读取订单成交销售行及赠品。 */
    List<OrderReadLine> lines(long orderId);

    /** 读取成交地址快照，无快照时返回 null。 */
    OrderAddress address(long orderId);

    /** 读取订单流转日志。 */
    List<OrderReadEvent> events(long orderId);

    /** 读取订单有效签收记录。 */
    List<OrderAcceptance> acceptances(long orderId);

    /** 按授权订单及仓配批次读取已登记实发、尚无任何签收结果的交易行，短收和拒收也视为已登记。 */
    List<PendingShipmentLine> pendingShipmentLines(String orderNo, List<String> shipmentNos);

    /** 交易实发快照，按来源类型和行号区分同号的赠品与实购。 */
    record PendingShipmentLine(String shipmentNo, LocalDateTime shippedAt, String itemKind, long lineId, int shippedQty) {}

    /** 按下单会员编号累计有效订单。 */
    long buyerOrderCount(String userNo);
}
