package com.rigour.mall.usecase.supply;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.supply.api.WarehouseFulfillment;
import com.rigour.mall.supply.api.WarehouseFulfillment.AcceptanceForm;
import com.rigour.mall.supply.api.WarehouseFulfillment.Access;
import com.rigour.mall.supply.api.WarehouseFulfillment.Dispatch;
import com.rigour.mall.supply.api.WarehouseFulfillment.FulfillmentTask;
import com.rigour.mall.supply.api.WarehouseFulfillment.TaskFilter;
import com.rigour.mall.trade.api.TradeOrderAcceptances;
import com.rigour.mall.trade.api.TradeOrderAcceptances.Acceptance;
import com.rigour.mall.trade.api.TradeOrderAcceptances.AcceptedLine;
import com.rigour.mall.trade.api.TradeOrderAcceptances.Mode;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.trade.api.TradeOrderShipments;
import com.rigour.mall.trade.api.TradeOrderShipments.Shipment;
import com.rigour.mall.trade.api.TradeOrderShipments.ShippedLine;
import java.util.HashSet;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CustomerShipments {
    private final WarehouseFulfillment warehouse;
    private final TradeOrderAdministration orders;
    private final Optional<TradeOrderShipments> trade;
    private final StaffPlatform staff;
    private final TradeOrderReads reads;
    private final Optional<TradeOrderAcceptances> acceptances;
    private final CustomerAcceptanceFiles files;

    CustomerShipments(WarehouseFulfillment warehouse, TradeOrderAdministration orders,
                      Optional<TradeOrderShipments> trade, StaffPlatform staff, TradeOrderReads reads,
                      Optional<TradeOrderAcceptances> acceptances, CustomerAcceptanceFiles files) {
        this.warehouse = warehouse;
        this.orders = orders;
        this.trade = trade;
        this.staff = staff;
        this.reads = reads;
        this.acceptances = acceptances;
        this.files = files;
    }

    public PageResponse<FulfillmentTask> tasks(Actor actor, long id, TaskFilter filter, int page, int size) {
        var access = new Access(SupplyAccess.units(actor, "warehouseDetail"),
                SupplyAccess.optionalUnits(actor, "warehouseDetail", "warehouseDetail.ship"),
                SupplyAccess.optionalUnits(actor, "warehouseDetail", "warehouseDetail.accept"),
                trade.isPresent(), acceptances.isPresent());
        var result = warehouse.tasks(access, id, filter, page, size);
        var candidates = result.items().stream().filter(FulfillmentTask::canAccept)
                .map(FulfillmentTask::orderNo).distinct().toList();
        if (candidates.isEmpty()) {
            return result;
        }
        // 小程序签收不产生仓管登记快照。只核对本页允许登记的任务，不用整单状态推测批次。
        var signed = new HashSet<String>();
        for (var order : reads.heads(candidates)) {
            for (var acceptance : reads.acceptances(order.id())) {
                signed.add(acceptance.shipmentNo());
            }
        }
        var items = result.items().stream()
                .map(task -> task.canAccept() && signed.contains(task.shipmentNo()) ? task.acceptedByTrade() : task)
                .toList();
        return PageResponse.of(items, result.total(), page, size);
    }

    /** 权限核对后先锁交易单。仓储实发、交易累计和审计一起提交，交易尚未接入时禁止出库。 */
    // 两仓并发时，后取得订单锁的一批必须能读到上一批实发后的交易累计值。
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public String ship(Actor actor, long id, String taskNo, Dispatch form) {
        var units = SupplyAccess.units(actor, "warehouseDetail", "warehouseDetail.ship");
        String orderNo = warehouse.orderNo(units, id, taskNo);
        var writer = trade.orElseThrow(() -> BizException.stateConflict("交易实发接口尚未接入，不能出库"));
        lockOrder(orderNo);
        long actorId = actor.access().id();
        var result = warehouse.ship(units, actorId, id, orderNo, taskNo, form);
        var shipment = result.shipment();
        if (!result.replay()) {
            var lines = shipment.lines().stream()
                    .map(l -> new ShippedLine(l.itemKind(), l.lineId(), l.shippedQty()))
                    .toList();
            writer.recordShipment(new Shipment(orderNo, shipment.shipmentNo(), shipment.shippedAt(), actorId, lines));
            staff.record(actor, "仓库管理", "客户订单出库", shipment.shipmentNo(), true);
        }
        return shipment.shipmentNo();
    }

    /** 有效签收须由交易确认。先识别员工请求重放，再核对小程序等其他入口是否已经签收。 */
    @Transactional(propagation = Propagation.NEVER)
    public String accept(Actor actor, long id, String taskNo, AcceptanceForm form) {
        var units = SupplyAccess.units(actor, "warehouseDetail", "warehouseDetail.accept");
        String orderNo = warehouse.orderNo(units, id, taskNo);
        var writer = acceptances.orElseThrow(() -> BizException.stateConflict("交易签收接口尚未接入，不能登记"));
        var target = warehouse.proofTarget(units, id, taskNo, form.shipmentNo());
        long actorId = actor.access().id();
        return files.submit(target, actorId, form.proofKeys(), proofKeys -> {
            long orderId = lockOrder(orderNo);
            var result = warehouse.collect(units, actorId, id, orderNo, taskNo, form);
            if (result.replay()) {
                return result;
            }
            var receipt = result.receipt();
            if (proofKeys.size() != receipt.proofKeys().size()) {
                throw BizException.badRequest("签收凭证不可用，请重新上传");
            }
            if (reads.acceptances(orderId).stream().anyMatch(a -> receipt.shipmentNo().equals(a.shipmentNo()))) {
                throw BizException.stateConflict("交易侧已有该批次的有效签收，请核对原记录");
            }
            var lines = receipt.lines().stream()
                    .map(l -> new AcceptedLine(l.itemKind(), l.lineId(), l.acceptedQty(), l.rejectedQty()))
                    .toList();
            var command = new Acceptance(orderNo, receipt.shipmentNo(), receipt.acceptanceNo(),
                    Mode.STAFF_PROOF, actorId, receipt.acceptedAt(), proofKeys, lines);
            if (!writer.recordAcceptance(command)) {
                throw BizException.stateConflict("该配送批次已在交易侧登记，请核对签收回执");
            }
            staff.record(actor, "仓库管理", "登记客户签收", receipt.acceptanceNo(), true);
            return result;
        });
    }

    private long lockOrder(String orderNo) {
        Long orderId = orders.lockOrder(orderNo);
        if (orderId == null) {
            throw BizException.stateConflict("未找到任务所属订单");
        }
        return orderId;
    }
}
