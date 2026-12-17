package com.rigour.mall.usecase.supply;

import com.rigour.mall.aftersale.api.WarehouseReturns;
import com.rigour.mall.catalog.api.OrderCatalogReads;
import com.rigour.mall.catalog.api.OrderCatalogReference;
import com.rigour.mall.finance.api.WarehouseInvoices;
import com.rigour.mall.supply.api.Inventory;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

@Service
public class WarehouseActivity {
    /** 任务行按基础件计量。接单快照与当前商品主档分开展示，实发只通过配送行计入累计。 */
    public record TaskLine(String skuCode, String productName, int quantity, int reservedQty, int shortageQty,
                           int shippedQty, boolean taskAvailable) {
        TaskLine(Inventory.Fulfillment line) {
            this(line.skuCode(), line.productName(), line.quantity(), line.reservedQty(),
                    line.quantity() - line.reservedQty() - line.shippedQty(), line.shippedQty(),
                    "PENDING".equals(line.taskStatus()));
        }
    }

    public record Row(String status, String no, String skuId, Integer qty, String trackingNo, Instant occurredAt,
                      String orderNo, String lineId, String itemKind, TaskLine taskLine, String carrierName,
                      Instant shippedAt) {
        Row(Inventory.Fulfillment line) {
            this(line.status(), line.no(), line.skuId(), line.qty(), line.trackingNo(), line.occurredAt(),
                    line.orderNo(), line.lineId(), line.itemKind(),
                    line.quantity() == null ? null : new TaskLine(line), line.carrierName(), line.shippedAt());
        }

        Row(String status, String no, String skuId, Integer qty, String trackingNo, Instant occurredAt) {
            this(status, no, skuId, qty, trackingNo, occurredAt, null, null, null, null, null, null);
        }
    }

    private final Inventory inventory;
    private final WarehouseInvoices invoices;
    private final WarehouseReturns returns;

    private final OrderCatalogReads catalog;

    WarehouseActivity(Inventory inventory, WarehouseInvoices invoices, WarehouseReturns returns, OrderCatalogReads catalog) {
        this.catalog = catalog;
        this.inventory = inventory;
        this.invoices = invoices;
        this.returns = returns;
    }

    public List<Row> list(Set<Long> units, long warehouse) {
        var orders = new HashSet<String>();
        var shipments = new HashSet<String>();
        var result = new ArrayList<Row>();
        // 订单可能跨仓。只从授权仓的履约记录取订单号和发货单号，不将整份订单的商品或客户资料带回。
        for (var line : inventory.fulfillment(units, warehouse)) {
            result.add(new Row(line));
            orders.add(line.orderNo());
            if (line.shipmentNo() != null) {
                shipments.add(line.shipmentNo());
            }
        }
        if (!orders.isEmpty()) {
            for (var request : invoices.pending(orders)) {
                result.add(new Row("INVOICE", request.no(), null, null, null, request.appliedAt()));
            }
        }
        if (!shipments.isEmpty()) {
            var items = returns.items(shipments);
            // 仓库接口沿用内部规格 ID，按售后行的规格编码一次批量还原，包含已停售规格。
            var skuIds = catalog.references(items.stream().map(WarehouseReturns.Item::skuCode).distinct().toList())
                    .stream().collect(Collectors.toMap(OrderCatalogReference::skuCode, sku -> Long.toString(sku.id())));
            for (var item : items) {
                result.add(new Row(item.completed() ? "RETURNED" : "AFTERSALE", item.no(), skuIds.get(item.skuCode()),
                        item.qty(), item.trackingNo(), item.time()));
            }
        }
        return result;
    }
}
