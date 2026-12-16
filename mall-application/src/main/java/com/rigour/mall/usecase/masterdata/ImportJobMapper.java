package com.rigour.mall.usecase.masterdata;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface ImportJobMapper {
    int insert(@Param("id") long id, @Param("number") String number, @Param("type") String type,
            @Param("source") String source, @Param("count") int count, @Param("operator") long operator);
}
