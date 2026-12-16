package com.rigour.mall.supply.internal;

import com.rigour.mall.supply.api.EvidenceStore.Photo;
import java.util.Set;
import org.apache.ibatis.annotations.Mapper;

@Mapper
interface EvidenceMapper {
    int upload(long id, String key, long actor, String mime, byte[] bytes);
    int bind(long actor, String key, String type, long businessId, long warehouse);
    Photo read(long actor, String key, Set<Long> delivery, Set<Long> transfer, Set<Long> acceptance);
    int purge(long actor);
}
