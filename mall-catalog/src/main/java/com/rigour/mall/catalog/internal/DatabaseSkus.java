package com.rigour.mall.catalog.internal;

import com.rigour.mall.catalog.api.SkuDirectory;
import com.rigour.mall.foundation.PageResponse;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
class DatabaseSkus implements SkuDirectory {
    private final SkuMapper mapper;

    DatabaseSkus(SkuMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public PageResponse<Sku> search(String keyword, int page, int size) {
        PageResponse.validate(page, size);
        var rows = mapper.find(keyword, null, null, true, (long) (page - 1) * size, size);
        return PageResponse.of(rows, mapper.count(keyword), page, size);
    }

    @Override
    public List<Sku> active(List<Long> ids) {
        return ids.isEmpty() ? List.of() : mapper.find(null, ids, null, true, 0, 0);
    }

    @Override
    public List<Sku> byCodes(List<String> codes) {
        return codes.isEmpty() ? List.of() : mapper.find(null, null, codes, true, 0, 0);
    }

    @Override
    public boolean hasImage(String key) {
        return mapper.hasImage(key);
    }

    @Override
    public List<Sku> inventory(List<Long> ids) {
        return ids.isEmpty() ? List.of() : mapper.find(null, ids, null, false, 0, 0);
    }
}
