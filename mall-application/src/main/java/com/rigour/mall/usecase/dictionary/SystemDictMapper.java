package com.rigour.mall.usecase.dictionary;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface SystemDictMapper {
    /** 一次查询所有请求分组，类型和字典项均须处于启用且未删除状态。 */
    List<DictRow> selectActiveItemsByCodes(@Param("codes") List<String> codes);
}
