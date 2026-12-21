package com.rigour.mall.usecase.supply;

import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.usecase.aftersale.AfterSaleQueries;
import com.rigour.mall.usecase.aftersale.AfterSaleView;
import com.rigour.mall.catalog.api.OrderCatalogReads;
import com.rigour.mall.catalog.api.OrderCatalogReference;
import com.rigour.mall.finance.api.WarehouseInvoices;
import com.rigour.mall.supply.api.Inventory;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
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
                      Instant shippedAt, AfterSaleView.Stock afterSale, Integer applicableQty, Integer signedQty) {
        Row(Inventory.Fulfillment line, Integer available, Integer signed) {
            this(line.status(), line.no(), line.skuId(), line.qty(), line.trackingNo(), line.occurredAt(),
                    line.orderNo(), line.lineId(), line.itemKind(),
                    line.quantity() == null ? null : new TaskLine(line), line.carrierName(), line.shippedAt(),
                    null, available, signed);
        }

        Row(String status, String no, String skuId, Integer qty, String trackingNo, Instant occurredAt) {
            this(status, no, skuId, qty, trackingNo, occurredAt, null, null, null, null, null, null, null, null, null);
        }
    }

    private final Inventory inventory;
    private final WarehouseInvoices invoices;
    private final AfterSaleQueries returns;

    private final OrderCatalogReads catalog;

    WarehouseActivity(Inventory inventory, WarehouseInvoices invoices, AfterSaleQueries returns, OrderCatalogReads catalog) {
        this.catalog = catalog;
        this.inventory = inventory;
        this.invoices = invoices;
        this.returns = returns;
    }

    public List<Row> list(Actor actor, Set<Long> units, long warehouse) {
        var orders = new HashSet<String>();
        var shipments = new HashMap<String, String>();
        var result = new ArrayList<Row>();
        // 订单可能跨仓。只从授权仓的履约记录取订单号和发货单号，不将整份订单的商品或客户资料带回。
        var lines = inventory.fulfillment(units, warehouse);
        for (var line : lines) {
            orders.add(line.orderNo());
            if (line.shipmentNo() != null) {
                shipments.put(line.shipmentNo(), line.orderNo());
            }
        }
        var sales = shipments.isEmpty() ? null : returns.warehouse(actor, warehouse, shipments);
        for (var line : lines) {
            Long id = sales == null || line.shipmentNo() == null || line.lineId() == null
                    ? null : Long.valueOf(line.lineId());
            result.add(new Row(line, id == null ? null : sales.available().get(id),
                    id == null ? null : sales.signed().get(id)));
        }
        if (!orders.isEmpty()) {
            for (var request : invoices.pending(orders)) {
                result.add(new Row("INVOICE", request.no(), null, null, null, request.appliedAt()));
            }
        }
        if (sales != null && !sales.rows().isEmpty()) {
            var items = sales.rows();
            // 仓库接口沿用内部规格 ID，按售后行的规格编码一次批量还原，包含已停售规格。
            var skuIds = catalog.references(items.stream().map(AfterSaleView.Activity::skuCode).distinct().toList())
                    .stream().collect(Collectors.toMap(OrderCatalogReference::skuCode, sku -> Long.toString(sku.id())));
            for (var item : items) {
                result.add(new Row(item.done() ? "RETURNED" : "AFTERSALE", item.no(), skuIds.get(item.skuCode()),
                        item.quantity(), item.trackingNo(), item.createdAt(), item.orderNo(),
                        Long.toString(item.itemId()), item.kind(), null, null, null, item.detail(), null, null));
            }
        }
        return result;
    }
}
