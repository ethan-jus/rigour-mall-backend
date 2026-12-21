package com.rigour.mall.supply.api;

import java.util.List;
import java.util.Set;

/** 原发货仓按基础件办理售后，写操作随已授权、已锁单的售后事务提交。 */
public interface AfterSaleInventory {
    /** delivery 必须来自与实际签收行唯一匹配的配送记录，quantity 为足额合格的核收件数。 */
    record Line(String afterSaleNo, long itemId, DispatchedGoods.Line delivery, int quantity) {}

    /** 入库并尝试预占换货。返回 false 表示已入库但换货缺货，保留本次已占批次。 */
    boolean receive(Line line, boolean exchange, long actor);

    /** 补货后仅补占换货缺口。已备齐返回 true。 */
    boolean reserve(Line line, long actor);

    /** 逐批冲销本售后行预占，不能挪用普通订单的库存。 */
    void ship(Line line, long actor);

    /** 批量核实授权范围内的售后入库批次和流水，返回有完整凭据的明细 ID。 */
    Set<Long> receivedItems(List<Line> lines);

    /** 已入库、换货足额预占且尚未出库时才允许补发。 */
    boolean reserved(Line line);

    /** 批量核实本仓有权办理的候选行，返回可补发的售后行 ID。缺失或异常的凭据不放行。 */
    Set<Long> reservedItems(List<Line> lines);

    /** 批量核实授权范围内已补发的候选行，只有入库、足额预占及逐批扣减凭据齐全时才返回明细 ID。 */
    Set<Long> shippedItems(List<Line> lines);

    /** 以实际入库批次和库存流水核验办理结果，换货还须逐批核对扣减。 */
    boolean completed(Line line, boolean exchange);
}
