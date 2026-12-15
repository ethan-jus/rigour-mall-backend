package com.rigour.mall.web.admin.supply;

import com.rigour.mall.catalog.api.SkuDirectory.Sku;
import com.rigour.mall.supply.api.OrderSupplierLabel;
import com.rigour.mall.supply.api.OrderSupplyReads;
import com.rigour.mall.web.admin.supply.SupplyController.Product;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

@Component
class InventoryProducts {
    private final OrderSupplyReads supply;

    InventoryProducts(OrderSupplyReads supply) {
        this.supply = supply;
    }

    List<Product> describe(List<Sku> items) {
        var codes = items.stream().map(Sku::supplierCode).filter(Objects::nonNull).distinct().toList();
        if (codes.isEmpty()) {
            return items.stream().map(Product::new).toList();
        }
        var names = supply.supplierLabels(codes).stream()
                .collect(Collectors.toMap(OrderSupplierLabel::supplierCode, OrderSupplierLabel::name));
        return items.stream().map(s -> new Product(s, names.get(s.supplierCode()))).toList();
    }
}
