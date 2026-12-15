package com.rigour.mall.supply.internal;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.supply.api.StockPlans.DeliveryItem;
import com.rigour.mall.supply.api.StockPlans.DispatchLine;
import com.rigour.mall.supply.api.StockPlans.Inspection;
import com.rigour.mall.supply.api.StockPlans.InspectionLine;
import com.rigour.mall.supply.api.StockPlans.Item;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

final class StockPlanRules {
    private StockPlanRules() {}

    static int pieces(String mode, int inputQty, int packQty) {
        if (inputQty <= 0 || packQty <= 0) {
            throw BizException.badRequest("备货数量和箱规必须是正整数");
        }
        long qty = switch (mode) {
            case "PIECE" -> inputQty;
            case "BOX" -> (long) inputQty * packQty;
            default -> throw BizException.badRequest("请选择按件或按箱备货");
        };
        if (qty > Integer.MAX_VALUE) {
            throw BizException.badRequest("折合件数过大");
        }
        return (int) qty;
    }

    static void requireDate(LocalDate date) {
        if (date == null || date.getYear() < 1000 || date.getYear() > 9999) {
            throw BizException.badRequest("日期不在有效范围内");
        }
    }

    record Shipment(Item item, int qty) {}

    static List<Shipment> shipment(Map<Long, Item> items, List<DispatchLine> lines) {
        var result = new ArrayList<Shipment>();
        var seen = new HashSet<Long>();
        for (var line : lines) {
            Item item = items.get(line.planItemId());
            if (item == null) {
                throw BizException.notFound("未找到计划明细");
            }
            if (!seen.add(line.planItemId()) || line.shippedQty() <= 0) {
                throw BizException.badRequest("发货明细重复或数量不是正整数");
            }
            if (line.shippedQty() > item.remainingQty()) {
                throw BizException.stateConflict("本批发货超过批准量扣除合格和在途后的余量");
            }
            if (!result.isEmpty()) {
                Item first = result.getFirst().item();
                // 老单可能没有品类快照，仍可逐行发货，不能据此判定多行同品类。
                if (first.categoryName() == null || first.categoryName().isBlank()
                        || item.categoryName() == null || item.categoryName().isBlank()) {
                    throw BizException.stateConflict("缺少品类快照，请逐行登记发货");
                }
                if (!first.receivingWarehouseId().equals(item.receivingWarehouseId())
                        || !first.categoryName().equals(item.categoryName())) {
                    throw BizException.badRequest("同一批次的收货仓和品类必须一致");
                }
            }
            result.add(new Shipment(item, line.shippedQty()));
        }
        if (result.isEmpty()) {
            throw BizException.badRequest("请至少选择一条发货明细");
        }
        // 多单并发时按相同顺序更新同仓 SKU，避免交叉持有库存行锁。
        result.sort(Comparator.comparingLong(row -> Long.parseLong(row.item().skuId())));
        return result;
    }

    record Inspected(Item item, InspectionLine line) {}

    static List<Inspected> inspection(Map<Long, Item> items, Map<Long, DeliveryItem> batch,
                                      Inspection form) {
        var result = new ArrayList<Inspected>();
        var seen = new HashSet<Long>();
        for (var line : form.items()) {
            DeliveryItem delivered = batch.get(line.deliveryItemId());
            if (delivered == null) {
                throw BizException.notFound("未找到本批次的发货明细");
            }
            Item item = items.get(Long.valueOf(delivered.planItemId()));
            long qty = (long) line.qualifiedQty() + line.rejectedQty();
            if (!seen.add(line.deliveryItemId()) || line.qualifiedQty() < 0 || line.rejectedQty() < 0 || qty == 0) {
                throw BizException.badRequest("验收明细不能重复，合格和拒收数必须非负且合计大于零");
            }
            if (qty > delivered.pendingQty()) {
                throw BizException.stateConflict("验收数量超过本批次待验数");
            }
            if (line.rejectedQty() > 0 && (form.remark() == null || form.remark().isBlank())) {
                throw BizException.badRequest("含拒收商品时请填写拒收原因");
            }
            result.add(new Inspected(item, line));
        }
        if (result.isEmpty()) {
            throw BizException.badRequest("请至少填写一条验收明细");
        }
        result.sort(Comparator.comparingLong(row -> Long.parseLong(row.item().skuId())));
        return result;
    }
}
