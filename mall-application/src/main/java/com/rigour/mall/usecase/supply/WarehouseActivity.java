package com.rigour.mall.usecase.supply;

import com.rigour.mall.aftersale.api.WarehouseReturns;
import com.rigour.mall.finance.api.WarehouseInvoices;
import com.rigour.mall.supply.api.Inventory;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;

@Service
public class WarehouseActivity {
    public record Row(String status, String no, String skuId, Integer qty, String trackingNo, Instant occurredAt) {}

    private final Inventory inventory;
    private final WarehouseInvoices invoices;
    private final WarehouseReturns returns;

    WarehouseActivity(Inventory inventory, WarehouseInvoices invoices, WarehouseReturns returns) {
        this.inventory = inventory;
        this.invoices = invoices;
        this.returns = returns;
    }

    public List<Row> list(Set<Long> units, long warehouse) {
        var orders = new HashSet<Long>();
        var shipments = new HashSet<Long>();
        var result = new ArrayList<Row>();
        // 订单可能跨仓。只从授权仓的履约记录取 ID，不将整份订单的商品或客户资料带回。
        for (var line : inventory.fulfillment(units, warehouse)) {
            result.add(new Row(line.status(), line.no(), line.skuId(), line.qty(), line.trackingNo(), line.occurredAt()));
            orders.add(line.orderId());
            if (line.shipmentId() != null) {
                shipments.add(line.shipmentId());
            }
        }
        if (!orders.isEmpty()) {
            for (var request : invoices.pending(orders)) {
                result.add(new Row("INVOICE", request.no(), null, null, null, request.appliedAt()));
            }
        }
        if (!shipments.isEmpty()) {
            for (var item : returns.items(shipments)) {
                result.add(new Row(item.completed() ? "RETURNED" : "AFTERSALE", item.no(), item.skuId(),
                        item.qty(), item.trackingNo(), item.time()));
            }
        }
        return result;
    }
}
