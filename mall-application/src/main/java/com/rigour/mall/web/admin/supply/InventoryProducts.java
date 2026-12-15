package com.rigour.mall.web.admin.supply;

import com.rigour.mall.catalog.api.SkuDirectory.Sku;
import com.rigour.mall.supply.api.WarehouseDirectory;
import com.rigour.mall.supply.api.WarehouseDirectory.Supplier;
import com.rigour.mall.web.admin.supply.SupplyController.Product;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

@Component
class InventoryProducts {
    private final WarehouseDirectory warehouses;

    InventoryProducts(WarehouseDirectory warehouses) {
        this.warehouses = warehouses;
    }

    List<Product> describe(List<Sku> items) {
        var ids = items.stream().map(Sku::supplierId).filter(Objects::nonNull).distinct().toList();
        var names = warehouses.suppliers(ids).stream().collect(Collectors.toMap(Supplier::id, Supplier::name));
        return items.stream().map(s -> new Product(s, names.get(s.supplierId()))).toList();
    }
}
