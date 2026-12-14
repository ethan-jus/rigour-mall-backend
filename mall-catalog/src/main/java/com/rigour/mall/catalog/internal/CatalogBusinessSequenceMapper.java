package com.rigour.mall.catalog.internal;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 读取和更新商城业务编号的持久流水。 */
@Mapper
interface CatalogBusinessSequenceMapper {
    /** 按业务编码锁定流水，返回已分配的最大编号。 */
    long lockLastAllocated(@Param("sequenceCode") String sequenceCode);

    /** 保存已分配的最大流水及最后分配人。 */
    int updateLastAllocated(@Param("sequenceCode") String sequenceCode, @Param("lastValue") long lastValue,
                            @Param("actorId") long actorId);
}
