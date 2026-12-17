package com.rigour.mall.web.admin.supply;

import com.rigour.mall.catalog.api.SkuDirectory.Sku;
import com.rigour.mall.supply.api.OrderSupplierLabel;
import com.rigour.mall.supply.api.OrderSupplyReads;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import com.rigour.mall.web.admin.supply.SupplyController.Product;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

@Component
class InventoryProducts {
    private final OrderSupplyReads supply;
    private final SystemDictionaries dictionaries;

    InventoryProducts(OrderSupplyReads supply, SystemDictionaries dictionaries) {
        this.supply = supply;
        this.dictionaries = dictionaries;
    }

    List<Product> describe(List<Sku> items) {
        if (items.isEmpty()) {
            return List.of();
        }
        var units = dictionaries.productUnits();
        var codes = items.stream().map(Sku::supplierCode).filter(Objects::nonNull).distinct().toList();
        Map<String, String> names = codes.isEmpty() ? Map.of() : supply.supplierLabels(codes).stream()
                .collect(Collectors.toMap(OrderSupplierLabel::supplierCode, OrderSupplierLabel::name));
        return items.stream().map(s -> {
            String name = s.supplierCode() == null ? null : names.get(s.supplierCode());
            return new Product(s, name, s.supplierCode(), units.base(s.unitName()));
        }).toList();
    }
}
