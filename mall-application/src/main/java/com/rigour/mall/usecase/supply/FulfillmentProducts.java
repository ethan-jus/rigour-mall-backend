package com.rigour.mall.usecase.supply;

import com.rigour.mall.catalog.api.SkuDirectory;
import com.rigour.mall.supply.api.FulfillmentCatalog;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

@Component
class FulfillmentProducts implements FulfillmentCatalog {
    private final SkuDirectory skus;

    FulfillmentProducts(SkuDirectory skus) {
        this.skus = skus;
    }

    @Override
    public Map<String, Product> products(List<String> codes) {
        return skus.byCodes(codes).stream().collect(Collectors.toMap(SkuDirectory.Sku::skuCode,
                s -> new Product(s.id(), s.skuCode(), s.productName(), s.productCode(),
                        s.categoryName(), s.specSummary(), s.packQty(), s.imageKey())));
    }
}
