package com.rigour.mall.usecase.trade;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.supply.api.DispatchWarehouse;
import com.rigour.mall.supply.api.OrderFulfillment;
import com.rigour.mall.supply.api.OrderSupplyReads;
import com.rigour.mall.trade.api.TradeError;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.trade.api.TradeOrderReads;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/** 独立于放行事务，按已冻结的成交明细整单接单。失败只回滚此次仓储写入及接单结果。 */
@Service
public class OrderFulfillmentDispatcher {
    private static final Logger LOG = LoggerFactory.getLogger(OrderFulfillmentDispatcher.class);
    private final TradeOrderAdministration writes;
    private final TradeOrderReads orders;
    private final ObjectProvider<OrderFulfillment> supply;
    private final OrderSupplyReads routes;
    private final ObjectMapper json;

    OrderFulfillmentDispatcher(TradeOrderAdministration writes, TradeOrderReads orders,
                               ObjectProvider<OrderFulfillment> supply, OrderSupplyReads routes, ObjectMapper json) {
        this.writes = writes;
        this.orders = orders;
        this.supply = supply;
        this.routes = routes;
        this.json = json;
    }

    /** 只处理已提交的待推请求。其他实例正在推送、订单已推进或仓储未接入时跳过。 */
    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED, timeout = 30)
    public boolean dispatch(String no) {
        var warehouse = supply.getIfAvailable();
        if (warehouse == null) return false;
        Long orderId = writes.lockPendingFulfillment(no);
        if (orderId == null) return false;
        var lines = orders.lines(orderId);
        if (lines.stream().noneMatch(l -> "SALE".equals(l.itemKind()))
                || lines.stream().anyMatch(l -> !("SALE".equals(l.itemKind()) || "GIFT".equals(l.itemKind()))
                || l.orderId() != orderId || l.id() <= 0 || l.quantity() <= 0
                || l.shippedQty() != 0 || l.acceptedQty() != 0 || l.skuCode() == null || l.skuCode().isBlank()
                || (l.defaultWarehouseCode() != null && l.defaultWarehouseCode().isBlank()))) {
            throw TradeError.DISPATCH_DATA_INCOMPLETE.exception();
        }
        long missing = lines.stream().filter(l -> l.defaultWarehouseCode() == null).count();
        if (missing > 0) {
            // 已有任务（含撤销）、配送或差异记录时不能补改原接单参数，避免同键异参或重复分仓。
            if (!routes.operationalOrders(Map.of(orderId, no)).isEmpty()) {
                LOG.warn("订单已有仓储记录但成交仓码缺失，暂停分仓，订单号={} 缺仓行数={}", no, missing);
                throw TradeError.WAREHOUSE_ASSIGNMENT_LOCKED.exception();
            }
            // 仅补齐下单时未分配的总部仓。先提交仓码，下一轮才请求仓储，避免超时重试同键异参。
            var address = orders.address(orderId);
            if (address == null) throw TradeError.DISPATCH_ADDRESS_MISSING.exception();
            String code = DispatchWarehouse.preferredHeadquarters(routes.dispatchCandidates(address.cityCode(), true));
            if (code == null) {
                LOG.warn("暂无可用总部仓，保留待推请求，订单号={} 待分配行数={}", no, missing);
                return false;
            }
            if (writes.assignMissingWarehouses(no, code) != missing) {
                throw TradeError.DISPATCH_ITEMS_CHANGED.exception();
            }
            LOG.info("补齐订单缺失总部仓，下一轮推送，订单号={} 总部仓={} 明细行数={}", no, code, missing);
            return false;
        }
        var sources = lines.stream().map(line -> new OrderFulfillment.Line(line.itemKind(), line.id(),
                line.skuCode(), line.defaultWarehouseCode(), line.quantity())).toList();
        var command = new OrderFulfillment.Create(no, "release-" + no, sources);
        long start = System.nanoTime();
        DeliveryTransactionLog.observe("createFulfillment", no, command.requestKey(), start);
        LOG.info("createFulfillment 请求仓库接单，订单号={} 请求键={} 明细数={} 发货仓={}", no, command.requestKey(),
                sources.size(), sources.stream().map(OrderFulfillment.Line::defaultWarehouseCode)
                        .distinct().limit(8).map(OrderFulfillmentSnapshot::logCode).toList());
        try {
            var result = warehouse.createFulfillment(command);
            var snapshot = OrderFulfillmentSnapshot.created(no, orderId, lines, result);
            if (snapshot == null) {
                LOG.warn("createFulfillment 订单、任务、分仓、数量或阶段不符，忽略回包，订单号={}", no);
                throw TradeError.WAREHOUSE_RESPONSE_MISMATCH.exception();
            }
            LOG.info("createFulfillment 接单回包校验通过，订单号={} 阶段={} {} 耗时毫秒={}",
                    no, result.stage(), snapshot.logSummary(), (System.nanoTime() - start) / 1_000_000);
            writes.completeRequest(0L, "CREATE_FULFILLMENT", no, json.writeValueAsString(result.stage().name()));
            return true;
        } catch (RuntimeException ex) {
            LOG.warn("createFulfillment 仓库接单失败，订单号={} 请求键={} 异常={} 耗时毫秒={}", no, command.requestKey(),
                    ex instanceof BizException biz ? biz.errorCode() : ex.getClass().getSimpleName(),
                    (System.nanoTime() - start) / 1_000_000);
            throw ex;
        }
    }
}
