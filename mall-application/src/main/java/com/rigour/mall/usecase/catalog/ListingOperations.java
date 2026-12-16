package com.rigour.mall.usecase.catalog;

import com.rigour.mall.catalog.api.dto.Listing;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/** 组合原型后台页面使用的运营数据，保持小程序目录的查询口径独立。 */
@Service
public class ListingOperations {
    private final ListingOperationsMapper mapper;

    ListingOperations(ListingOperationsMapper mapper) {
        this.mapper = mapper;
    }

    public List<ListingSupplierOption> suppliers() {
        return mapper.suppliers();
    }

    public Map<String, String> supplierNames(List<String> skuCodes) {
        if (skuCodes.isEmpty()) {
            return Map.of();
        }
        return mapper.suppliersBySku(skuCodes).stream()
                .collect(Collectors.toMap(ListingSkuSupplier::skuCode, ListingSkuSupplier::supplierName));
    }

    /** 未传供应商时不筛选。已删除或无法识别的编号不得命中遗留商品。 */
    public boolean supplierMissing(String supplierCode) {
        return supplierCode != null && !supplierCode.isBlank() && !mapper.supplierExists(supplierCode.strip());
    }

    public Map<String, ListingOperationalData> metrics(List<Listing> listings) {
        if (listings.isEmpty()) {
            return Map.of();
        }
        return mapper.metrics(listings.stream().map(Listing::skuCode).distinct().toList()).stream()
                .collect(Collectors.toMap(ListingOperationalData::skuCode, Function.identity()));
    }
}
