package com.rigour.mall.usecase.dictionary;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface SystemDictMapper {
    /** 一次查询所有请求分组，历史回显可包含停用项。 */
    List<DictRow> selectItems(@Param("codes") List<String> codes, @Param("history") boolean history);
}
