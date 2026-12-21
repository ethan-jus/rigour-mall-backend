package com.rigour.mall.trade.api;

import java.time.LocalDateTime;
import java.util.List;

/** 所属领域向订单查询开放的只读数据。 */
public interface TradeOrderReads {
    /** 原赠品行编号、活动编号与成交快照，供退货时核实原门槛。 */
    record GiftTerms(long id, String ruleNo, String snapshot) {}

    List<GiftTerms> giftTerms(String orderNo);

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
    default List<OrderReadLine> lines(long orderId) {
        return linesByOrders(List.of(orderId));
    }

    /** 按已授权的订单批量读取实购行和赠品快照，订单内实购优先，各按行主键升序。 */
    List<OrderReadLine> linesByOrders(List<Long> orderIds);

    /** 批量读取订单实购销售行的在售货架编号，同单同商品只返回一次；赠品与空编号不返回。 */
    List<OrderSaleLine> saleLines(List<Long> orderIds);

    /** 订单与在售货架编号的成交关系，供首页热销按订单数统计。 */
    record OrderSaleLine(long orderId, String saleProductNo) {}

    /** 读取成交地址快照，无快照时返回 null。 */
    OrderAddress address(long orderId);

    /** 读取订单流转日志。 */
    List<OrderReadEvent> events(long orderId);

    /** 只读已授权订单的最终回执，包含异常批次。按订单号和配送批次号共同匹配，不能据此推算整单完成。 */
    List<DeliveryReceipt> deliveryReceipts(List<String> orderNos);

    /**
     * @param orderNo 来源订单编号
     * @param shipmentNo 客户配送批次号
     * @param acceptanceNo 最终回执编号
     * @param acceptedAt 登记的实际签收时间，UTC
     * @param discrepancy 实购或赠品至少一行拒收或短收
     * @param hasDetails 是否存在有效实签明细
     */
    record DeliveryReceipt(String orderNo, String shipmentNo, String acceptanceNo, LocalDateTime acceptedAt,
                           boolean discrepancy, boolean hasDetails) {
        /** 旧回执缺明细时，仅保留仓库已确认的签收状态。 */
        public boolean needsCheck(String warehouseStatus) {
            return discrepancy || !hasDetails && !"ACCEPTED".equals(warehouseStatus);
        }

        /** 完整实签与异常确认使用不同的配送字典值。 */
        public String shipmentStatus(String warehouseStatus) {
            return needsCheck(warehouseStatus) ? "EXCEPTION" : "ACCEPTED";
        }
    }

    /** 读取订单有效签收记录。 */
    List<OrderAcceptance> acceptances(long orderId);

    /** 按授权订单及仓配批次读取已登记实发、尚无任何签收结果的交易行，短收和拒收也视为已登记。 */
    List<PendingShipmentLine> pendingShipmentLines(String orderNo, List<String> shipmentNos);

    /** 交易实发快照，按来源类型和行号区分同号的赠品与实购。 */
    record PendingShipmentLine(String shipmentNo, LocalDateTime shippedAt, String itemKind, long lineId, int shippedQty) {}

    /** 按下单会员编号累计有效订单。 */
    long buyerOrderCount(String userNo);
}
