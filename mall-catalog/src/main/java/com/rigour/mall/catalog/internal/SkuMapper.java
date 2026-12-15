package com.rigour.mall.catalog.internal;

import com.rigour.mall.catalog.api.SkuDirectory.Sku;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface SkuMapper {
    boolean hasImage(String key);

    long count(@Param("keyword") String keyword);

    List<Sku> find(@Param("keyword") String keyword, @Param("ids") List<Long> ids,
                   @Param("codes") List<String> codes, @Param("active") boolean active,
                   @Param("offset") long offset, @Param("size") int size);
}
