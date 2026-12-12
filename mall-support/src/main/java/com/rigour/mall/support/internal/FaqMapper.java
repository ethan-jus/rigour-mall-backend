package com.rigour.mall.support.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface FaqMapper extends BaseMapper<FaqRow> {
    List<FaqRow> selectForStaff();

    List<FaqRow> selectPublished();

    int updateEnabledByVersion(
            @Param("id") long id,
            @Param("expectedVersion") long expectedVersion,
            @Param("enabled") boolean enabled);
}
